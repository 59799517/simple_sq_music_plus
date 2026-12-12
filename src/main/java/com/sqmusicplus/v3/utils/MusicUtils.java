package com.sqmusicplus.v3.utils;

import cn.hutool.core.img.ImgUtil;
import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.config.exception.SQException;
import com.sqmusicplus.v3.plug.base.hander.SearchHanderAbstract;
import com.sqmusicplus.v3.plug.entity.Album;
import lombok.extern.slf4j.Slf4j;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.*;
import org.jaudiotagger.tag.images.Artwork;
import org.jaudiotagger.tag.images.ArtworkFactory;
import org.jaudiotagger.tag.flac.FlacTag;
import org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture;
import org.jaudiotagger.tag.id3.ID3v24Tag;
import org.jaudiotagger.tag.mp4.Mp4Tag;
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag;
import ws.schild.jave.EncoderException;
import ws.schild.jave.MultimediaObject;
import ws.schild.jave.info.MultimediaInfo;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * @Classname MusicUtils
 * @Description 音乐工具类
 * @Version 1.0.0
 * @Date 2022/6/1 15:43
 * @Created by SQ
 */

@Slf4j
public class MusicUtils {


    public static final String KEY_ARTIST_DIR = "artistDir"; // 歌手目录
    public static final String KEY_ALBUM_DIR = "albumDir";   // 专辑目录
    public static final String KEY_SONG_DIR = "songDir";     // 歌曲所在目录 (完整目录)

    /**
     * 获取文件内容
     *
     * @param file
     * @return
     */
    public static MultimediaInfo getMediaFileInfo(File file) {
        MultimediaObject multimediaObject = new MultimediaObject(file);
        try {
            return multimediaObject.getInfo();
        } catch (EncoderException e) {
            log.error("获取文件信息失败：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 能写标签的音频后缀（jaudiotagger 2.0.3 有对应 reader/writer 的容器）
     * <p>按<b>后缀</b>选读写器，不按文件头猜：jaudiotagger 的
     * {@link AudioFileIO#read(File)} / {@link AudioFileIO#write(AudioFile)} 本身就是按后缀分发的，
     * 之前这里用 {@code FileTypeUtils.checkType} 判类型、非 flac/ogg 一律塞给 {@code MP3FileReader}，
     * 于是 .m4a 直接被当成 mp3 解析，抛 {@code No audio header found within xxx.m4a}，
     * 连带把已经下好的整首歌判成失败并删掉。</p>
     */
    private static final Set<String> TAG_WRITABLE_SUFFIXES = Set.of(
            "mp3", "flac", "ogg", "oga", "m4a", "mp4", "m4b", "m4p");

    /**
     * 明确不写标签的后缀：没有可用 writer（wma/ape/整轨镜像），跳过而不是让下载失败
     */
    private static final Set<String> TAG_SKIP_SUFFIXES = Set.of(
            "wma", "ape", "wav", "aiff", "aif", "dsf", "dff", "wv", "cue");

    /**
     * 标签库不是线程安全的，读写放同一把锁里串行；ffmpeg 是独立进程、各写各的文件，不占这把锁
     */
    private static final Object TAG_LOCK = new Object();

    /**
     * jaudiotagger 3.x 默认 {@code preserveFileIdentity=true}：写完标签不是把临时文件 rename 覆盖原文件，
     * 而是把临时文件内容再整份拷回原文件（多一遍读+写）。这里关掉、回到 2.x 的"tmp → rename"语义，
     * FLAC 大文件少一次全量拷贝。
     * <p>副作用：文件 inode 会变（属主/权限随新文件走）。原来 2.0.3 就是 rename，属于恢复旧行为；
     * 若以后要求保留原文件 inode（例如依赖硬链接/审计），把这一行删掉即可。</p>
     */
    static {
        TagOptionSingleton.getInstance().setPreserveFileIdentity(false);
        //3.x 的 FlacInfoReader 每个 metadata block 打一条 JUL INFO（Spring Boot 会把 JUL 桥到 SLF4J），
        //一首歌刷 3~5 行，压到 WARNING：真异常仍然能看到
        java.util.logging.Logger.getLogger("org.jaudiotagger").setLevel(java.util.logging.Level.WARNING);
    }

    public static MultimediaInfo setMediaFileInfo
            (File file,
             String title,
             String albumName,
             String artists,
             String comment,
             String lyrics,
             File image,
             String mainArtist,
             String  albumYear,
             Integer cd,
             Integer track,
             String tags
             ) {
        String suffix = "";
        boolean mp4 = false;
        boolean ffmpegTried = false;
        Mp4TagFallback.Mp4Meta meta = null;
        String ffmpeg = null;
        try {
            if (file == null || !file.exists()) {
                log.warn("写标签跳过：文件不存在 {}", file == null ? "null" : file.getAbsolutePath());
                return null;
            }
            if (StringUtils.isBlank(mainArtist)){
                mainArtist="群星";
            }
            suffix = suffixOf(file);
            mp4 = isMp4Suffix(suffix);
            if (TAG_SKIP_SUFFIXES.contains(suffix)) {
                log.info("写标签跳过：{} 是 .{}，当前标签库不支持写入，音频文件保留", file.getName(), suffix);
                return null;
            }
            if (!TAG_WRITABLE_SUFFIXES.contains(suffix)) {
                log.warn("写标签跳过：{} 后缀 .{} 不在可写列表 {} 内", file.getName(), suffix, TAG_WRITABLE_SUFFIXES);
                return null;
            }
            if (mp4) {
                meta = new Mp4TagFallback.Mp4Meta(title, albumName, artists, mainArtist, albumYear, tags,
                        track == null || track == 0 ? null : track.toString(),
                        cd == null || cd == 0 ? null : cd.toString(),
                        comment, lyrics);
                //m4a 一律先用 ffmpeg 重写：jaudiotagger 2.0.3 的 Mp4TagWriter 会先把整份文件复制到同目录
                //临时文件、再在临时文件上重建盒子树校验。200MB 的歌要白复制一遍，而且它只认最标准的
                //moov+mdat 布局，稍有不符（Apple 拉回来的分片 m4a、moov 在尾部、多 mdat）就报
                //"Unable to determine start of audio in file"，标签写不进去还留下几个残缺 .tmp。
                //ffmpeg 是一次流式重建，同样的文件既能写标签又能顺手把容器修标准。
                ffmpeg = Mp4TagFallback.ffmpegPath();
                if (ffmpeg != null) {
                    ffmpegTried = true;
                    if (Mp4TagFallback.rewrite(file, meta, image, ffmpeg)) {
                        Mp4TagFallback.deleteStaleTagTemp(file);
                        return null;
                    }
                    log.warn("ffmpeg 写标签失败，退回标签库再试一次：{}", file.getName());
                } else {
                    //没有 ffmpeg 时，大 m4a 交回标签库只会白复制一遍（200MB 实测 4s 起步，还留下残缺 .tmp），
                    //小文件代价低才值得一试
                    if (file.length() > 30L * 1024 * 1024) {
                        log.warn("没有可用的 ffmpeg，{} 是 {}MB 的 m4a，跳过写标签（音频保留）；"
                                        + "需要写标签请用 -Dffmpeg.path=/path/to/ffmpeg 指定可执行文件",
                                file.getName(), file.length() / 1024 / 1024);
                        Mp4TagFallback.deleteStaleTagTemp(file);
                        return null;
                    }
                    log.warn("没有可用的 ffmpeg，{} 退回标签库（小文件，失败代价低）", file.getName());
                }
            }

            //按后缀自动选 reader：m4a/mp4 走 Mp4FileReader，flac 走 FlacFileReader，ogg 走 OggFileReader
            //耗时统计放在锁外面：包含排队时间，能反映批量下载时标签写入的真实拖尾
            long tagStart = System.currentTimeMillis();
            long fileSize = file.length();
            synchronized (TAG_LOCK) {
                AudioFile af = AudioFileIO.read(file);
                Tag tag = ensureTag(af, suffix);

                if (image != null && image.exists()) {
                    setArtwork(tag, image);
                }
                setIfNotBlank(tag, FieldKey.TITLE, title);
                setIfNotBlank(tag, FieldKey.ALBUM, albumName);
                setIfNotBlank(tag, FieldKey.ARTIST, artists);
                setIfNotBlank(tag, FieldKey.COMMENT, comment);
                setIfNotBlank(tag, FieldKey.ALBUM_ARTIST, mainArtist);
                setIfNotBlank(tag, FieldKey.YEAR, albumYear);
                setIfNotBlank(tag, FieldKey.GENRE, tags);
                if (cd != null && cd != 0) {
                    setIfNotBlank(tag, FieldKey.DISC_NO, cd.toString());
                }
                if (track != null && track != 0) {
                    setIfNotBlank(tag, FieldKey.TRACK, track.toString());
                }
                setIfNotBlank(tag, FieldKey.LYRICS, lyrics);

                af.setTag(tag);
                //writer 同样按后缀分发：m4a → Mp4FileWriter，flac → FlacFileWriter
                AudioFileIO.write(af);
            }
            if (mp4) {
                //标签库写完也会留 .tmp，顺手清掉
                Mp4TagFallback.deleteStaleTagTemp(file);
            }
            //正常的 MP3/小 OGG 是毫秒级，不刷屏；FLAC 整份复制会到秒级，打 info 便于线上观察
            long tagCost = System.currentTimeMillis() - tagStart;
            if (tagCost >= 1000) {
                log.info("标签写入完成（含排队 {}ms）：{}（.{}，{}MB）", tagCost, file.getName(), suffix,
                        String.format("%.1f", fileSize / 1024.0 / 1024.0));
            } else {
                log.debug("标签写入完成：{}（.{}，{}KB，耗时 {}ms）", file.getName(), suffix,
                        fileSize / 1024, tagCost);
            }
            return null;
        } catch (Exception e) {
            //标签库写不了不代表歌坏了：m4a 再让 ffmpeg 试一次（前面已经试过就不再重复）
            if (mp4 && ffmpeg != null && !ffmpegTried) {
                log.warn("标签库写入失败（{}），改用 ffmpeg 重写容器并写标签：{}，盒子=[{}]",
                        e.getMessage(), file == null ? "null" : file.getName(),
                        file == null || !file.exists() ? "文件不存在" : Mp4TagFallback.inspect(file));
                if (Mp4TagFallback.rewrite(file, meta, image, ffmpeg)) {
                    return null;
                }
            }
            if (mp4) {
                //m4a 走完 ffmpeg + 标签库都失败：音频是好的，不往外抛，避免上层把整首歌删掉
                Mp4TagFallback.deleteStaleTagTemp(file);
                log.error("m4a 标签写入失败，音频文件保留、跳过标签：{}（{} 字节），盒子=[{}]",
                        file == null ? "null" : file.getAbsolutePath(),
                        file == null || !file.exists() ? -1 : file.length(),
                        file == null || !file.exists() ? "文件不存在" : Mp4TagFallback.inspect(file), e);
                return null;
            }
            log.error("设置音频标签失败: {}（后缀 .{}）", file == null ? "null" : file.getAbsolutePath(), suffix, e);
            throw new RuntimeException("设置音频标签失败: " + (file == null ? "null" : file.getAbsolutePath()), e);
        }
    }

    /**
     * 是否是 mp4 系容器（标签写入策略跟 mp3/flac 不一样）
     */
    private static boolean isMp4Suffix(String suffix) {
        return "m4a".equals(suffix) || "mp4".equals(suffix) || "m4b".equals(suffix) || "m4p".equals(suffix);
    }

    /**
     * 取小写后缀（不含点），取不到返回空串
     */
    private static String suffixOf(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1);
    }

    /**
     * 文件没有标签块时按容器建一个空标签
     * <p>m4a 刚被 ffmpeg 重封装出来时可能连 {@code ilst} 都没有，
     * 直接 {@code af.getTag()} 拿到的就是 null，后面 setField 必 NPE。</p>
     */
    private static Tag ensureTag(AudioFile af, String suffix) {
        Tag tag = af.getTag();
        if (tag != null) {
            return tag;
        }
        Tag created;
        switch (suffix) {
            case "m4a":
            case "mp4":
            case "m4b":
            case "m4p":
                created = new Mp4Tag();
                break;
            case "flac":
                created = new FlacTag(VorbisCommentTag.createNewTag(), new ArrayList<MetadataBlockDataPicture>());
                break;
            case "ogg":
            case "oga":
                created = VorbisCommentTag.createNewTag();
                break;
            default:
                created = new ID3v24Tag();
                break;
        }
        af.setTag(created);
        return created;
    }

    /**
     * 写封面：失败只告警，不影响音频与其它标签
     */
    private static void setArtwork(Tag tag, File image) {
        try {
            BufferedImage bufferedImage = ImageIOUtils.read(image);
            if (bufferedImage == null) {
                log.warn("封面跳过：图片解不出来 {}", image.getAbsolutePath());
                return;
            }
            ImgUtil.write(bufferedImage, image);
            tag.setField(ArtworkFactory.createArtworkFromFile(image));
        } catch (Exception e) {
            log.warn("封面写入失败（音频与其它标签继续）：{} - {}", image.getName(), e.getMessage());
        }
    }

    /**
     * 字段为空就不写：mp4 等容器对空值 `setField` 会抛 FieldDataInvalidException
     */
    private static void setIfNotBlank(Tag tag, FieldKey key, String value) {
        if (StringUtils.isBlank(value)) {
            return;
        }
        try {
            tag.setField(key, value.trim());
        } catch (Exception e) {
            log.warn("标签字段写入失败 {}={}：{}", key, value, e.getMessage());
        }
    }


    /**
     * 获取插件
     * @param plugName 插件名称
     * @return
     */
    public static SearchHanderAbstract getPlugHander(String plugName,List<SearchHanderAbstract> searchHanderAbstractList){
        SearchHanderAbstract searchHanderAbstract = null;
        for (SearchHanderAbstract item : searchHanderAbstractList) {
            if(item.getPlugName().equals(plugName)){
                searchHanderAbstract = item;
            }
        }
        if (searchHanderAbstract==null){
            throw  new SQException("未知的搜索类型");
        }
        return searchHanderAbstract;
    }


    /**
     * 找到最大的bit
     * @param brTypes
     * @return
     */
    public static PlugBrType getMaxBr(List<PlugBrType> brTypes) {
        if (brTypes == null || brTypes.isEmpty()) {
            return null;
        }
        return brTypes.stream().max(Comparator.comparing(PlugBrType::getBit)).orElse(null);
    }


    // 变量分类配置
    private static final Set<String> ARTIST_VARS = Set.of("artists", "artist", "artistsId");
    private static final Set<String> ALBUM_VARS = Set.of("album", "albumId");
// ================== 公共入口方法 ==================

    /**
     * 解析路径模板
     *
     * @param template         主路径模板 (例如: "${artists}/${album}/${musicName}")
     * @param fallbackTemplate 备用模板 (主模板渲染失败时使用，可为 null)
     * @param pathTemplate     模板参数 Map (用于渲染)
     * @param separator        文件分隔符 (建议传入 File.separator)
     * @return 包含 artistDir, albumDir, songDir 的 HashMap，未找到则值为 null
     */
    // ================== 公共入口方法 ==================

    public static Map<String, String> parse(String template, String fallbackTemplate,
                                            Map<String, Object> pathTemplate, String separator) {

        Map<String, String> result = new HashMap<>();
        result.put(KEY_ARTIST_DIR, null);
        result.put(KEY_ALBUM_DIR, null);
        result.put(KEY_SONG_DIR, null);

        if (template == null || template.isEmpty()) return result;

        String sep = (separator == null) ? File.separator : separator;

        // 1. 归一化分隔符
        String activeTemplate = normalizeSeparator(template, sep);
        String safeFallback = (fallbackTemplate != null) ? normalizeSeparator(fallbackTemplate, sep) : null;

        // 2. 选择可用模板
        String finalTemplate = selectWorkingTemplate(activeTemplate, safeFallback, pathTemplate);
        if (finalTemplate == null) return result;

        // 3. 提取目录部分
        String dirTemplate = extractDirectoryPart(finalTemplate, sep);
        if (dirTemplate.isEmpty()) return result;

        // 4. 拆分路径段
        List<String> segments = splitAndClean(dirTemplate, sep);
        if (segments.isEmpty()) return result;

        // ================== 核心修复逻辑：范围截取 ==================

        // 5. 找到关键变量最后一次出现的索引
        int lastArtistIdx = -1;
        int lastAlbumIdx = -1;

        for (int i = 0; i < segments.size(); i++) {
            String seg = segments.get(i);
            if (containsAnyVariable(seg, ARTIST_VARS)) {
                lastArtistIdx = i; // 更新为当前索引，保证是最后一次出现
            }
            if (containsAnyVariable(seg, ALBUM_VARS)) {
                lastAlbumIdx = i; // 更新为当前索引
            }
        }

        // 6. 根据索引范围截取
        // 歌手目录：从 0 到 最后一个歌手变量 (包含)
        List<String> artistSegs = subListSafe(segments, 0, lastArtistIdx);

        // 专辑目录：从 0 到 最后一个专辑变量 (包含)
        List<String> albumSegs = subListSafe(segments, 0, lastAlbumIdx);

        // 7. 渲染
        result.put(KEY_ARTIST_DIR, renderSegments(artistSegs, pathTemplate, sep));
        result.put(KEY_ALBUM_DIR, renderSegments(albumSegs, pathTemplate, sep));
        result.put(KEY_SONG_DIR, renderSegments(segments, pathTemplate, sep));

        return result;
    }

    // ================== 私有辅助方法 ==================

    /**
     * 安全截取 List：如果 endIdx < 0，返回空 list
     */
    private static List<String> subListSafe(List<String> list, int start, int endIdx) {
        if (endIdx < 0) return Collections.emptyList();
        // subList 是 [start, end)，所以要 +1
        int end = Math.min(endIdx + 1, list.size());
        return new ArrayList<>(list.subList(start, end));
    }

    private static String normalizeSeparator(String path, String sep) {
        return path.replace("/", sep).replace("\\", sep);
    }

    private static String selectWorkingTemplate(String main, String fallback, Map<String, Object> ctx) {
        if (tryRender(main, ctx)) return main;
        if (fallback != null && tryRender(fallback, ctx)) return fallback;
        return null;
    }

    private static boolean tryRender(String tpl, Map<String, Object> ctx) {
        try {
            SpelTemplateUtils.formatTemplateWithDollar(tpl, ctx);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String extractDirectoryPart(String template, String sep) {
        int lastIdx = template.lastIndexOf(sep);
        return (lastIdx != -1) ? template.substring(0, lastIdx) : "";
    }

    private static List<String> splitAndClean(String dirTemplate, String sep) {
        return Arrays.stream(dirTemplate.split(Pattern.quote(sep)))
                .filter(s -> s != null && !s.trim().isEmpty())
                .collect(Collectors.toList());
    }

    private static boolean containsAnyVariable(String segment, Set<String> keys) {
        for (String key : keys) {
            if (segment.contains("${" + key + "}")) return true;
        }
        return false;
    }

    private static String renderSegments(List<String> segments, Map<String, Object> ctx, String sep) {
        if (segments == null || segments.isEmpty()) return null;
        String tpl = String.join(sep, segments);
        try {
            String res = SpelTemplateUtils.formatTemplateWithDollar(tpl, ctx);
            return (res == null || res.trim().isEmpty()) ? null : res;
        } catch (Exception e) {
            return null;
        }
    }
}


