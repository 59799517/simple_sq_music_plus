package com.sqmusicplus.v3.utils;

import lombok.extern.slf4j.Slf4j;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.datatype.Artwork;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * m4a 容器兼容性自测（不联网）
 * <p>回答两个问题：</p>
 * <ol>
 *     <li>哪种容器能让 jaudiotagger 写标签、哪种会抛
 *     {@code Unable to determine start of audio in file}（= 顶层找不到 mdat）；</li>
 *     <li>{@link Mp4TagFallback} 的体检 + ffmpeg 兜底能不能把畸形容器救回来。</li>
 * </ol>
 * <p>样本从本机真实 m4a 复制，再用 ffmpeg 派生出分片/多分片/畸形三种容器，
 * 跑完自动清理，不在工程目录留文件。</p>
 *
 * @author shang
 */
@Slf4j
public class Mp4TagCompatTest {

    /**
     * 任意一首真实 m4a 当样本，缺了就直接跳过（CI 上没有这个目录）
     */
    private static final File SAMPLE = new File(
            "D:/music/工体东路没有人/A Southern City In A Late Spring Day (春末的南方城市) [Live].m4a");

    private static final Pattern BOX = Pattern.compile("([a-z0-9]{4})@(\\d+)\\+(\\d+)");

    public static void main(String[] args) {
        if (!SAMPLE.exists()) {
            log.warn("缺少样本，跳过：{}", SAMPLE.getAbsolutePath());
            return;
        }
        File work = new File(System.getProperty("java.io.tmpdir"), "mp4tag-test");
        if (!work.exists() && !work.mkdirs()) {
            log.error("建不了工作目录 {}", work.getAbsolutePath());
            return;
        }
        try {
            File orig = copyTo(work, SAMPLE, "orig.m4a");
            log.info("\n########## orig.m4a（普通容器，{} 字节）", orig.length());
            log.info("  顶层盒子：{}", topLevelBoxes(orig));
            tryWrite(orig);

            File multi = new File(work, "multi.m4a");
            if (ffmpeg("-i", orig.getAbsolutePath(), "-map", "0:a", "-c:a", "copy",
                    "-movflags", "+frag_keyframe+empty_moov", "-frag_duration", "10000000",
                    multi.getAbsolutePath())) {
                log.info("\n########## multi.m4a（多分片 fMP4，{} 字节）", multi.length());
                log.info("  顶层盒子：{}", head(topLevelBoxes(multi), 6));
                tryWrite(multi);
            }

            File broken = copyTo(work, orig, "broken.m4a");
            long mdatPos = firstBoxPos(broken, "mdat");
            if (mdatPos < 0) {
                log.warn("样本里没有 mdat，跳过畸形用例");
                return;
            }
            //把 mdat 的 type 改成 zzzz：音频数据还在，但顶层已经没有 mdat 了
            corruptMdatType(broken, mdatPos);
            log.info("\n########## broken.m4a（顶层无 mdat，模拟线上报错）");
            log.info("  顶层盒子：{}", topLevelBoxes(broken));
            log.info("  体检 hasLocatableMdat={}（期望 false）", Mp4TagFallback.hasLocatableMdat(broken));
            log.info("  ffmpeg={}", Mp4TagFallback.ffmpegPath());
            boolean repaired = Mp4TagFallback.rewrite(broken,
                    new Mp4TagFallback.Mp4Meta("修复标题", "修复专辑", "修复歌手", "修复专辑歌手",
                            "2024", "Pop", "3", "1", "修复备注", null), null, Mp4TagFallback.ffmpegPath());
            log.info("  ffmpeg 兜底写入={}（期望 true）", repaired);
            log.info("  修复后盒子：{}", topLevelBoxes(broken));
            log.info("  修复后 hasLocatableMdat={}（期望 true）", Mp4TagFallback.hasLocatableMdat(broken));
            AudioFile af = AudioFileIO.read(broken);
            log.info("  读回 TITLE={}，ALBUM={}，ARTIST={}，TRACK={}",
                    af.getTag().getFirst(FieldKey.TITLE), af.getTag().getFirst(FieldKey.ALBUM),
                    af.getTag().getFirst(FieldKey.ARTIST), af.getTag().getFirst(FieldKey.TRACK));

            //带封面：确认 -disposition:v:0 attached_pic 真的被当成封面，而不是多出一条视频轨
            File withCover = copyTo(work, orig, "broken-cover.m4a");
            corruptMdatType(withCover, mdatPos);
            File cover = makeCover(work);
            boolean ok = Mp4TagFallback.rewrite(withCover,
                    new Mp4TagFallback.Mp4Meta("带封面标题", "带封面专辑", "带封面歌手", null,
                            "2024", null, null, null, null, null), cover, Mp4TagFallback.ffmpegPath());
            List<Artwork> artworks = readArtworks(withCover);
            log.info("  带封面兜底写入={}（期望 true），artwork={}（期望 1）", ok, artworks == null ? 0 : artworks.size());

            //端到端：走 MusicUtils.setMediaFileInfo，验证线上入口不再抛异常
            File viaUtils = copyTo(work, orig, "broken-musicutils.m4a");
            corruptMdatType(viaUtils, mdatPos);
            try {
                MusicUtils.setMediaFileInfo(viaUtils, "工具标题", "工具专辑", "工具歌手",
                        "工具备注", null, cover, "工具专辑歌手", "2023", 1, 7, "Pop");
                AudioFile af3 = AudioFileIO.read(viaUtils);
                log.info("  MusicUtils 端到端：TITLE={}，ALBUM={}，ARTIST={}，TRACK={}，artwork={}",
                        af3.getTag().getFirst(FieldKey.TITLE), af3.getTag().getFirst(FieldKey.ALBUM),
                        af3.getTag().getFirst(FieldKey.ARTIST), af3.getTag().getFirst(FieldKey.TRACK),
                        af3.getTag().getArtworkList() == null ? 0 : af3.getTag().getArtworkList().size());
            } catch (Exception e) {
                log.error("  ❌ MusicUtils 端到端仍然抛异常（不应该）：{}", e.getMessage());
            }
        } catch (Exception e) {
            log.error("自测执行失败", e);
        } finally {
            cleanupDir(work);
        }
    }

    /**
     * 列出顶层 box 的 type@pos+size
     */
    public static List<String> topLevelBoxes(File file) {
        List<String> boxes = new ArrayList<>();
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long pos = 0;
            while (pos + 8 <= length && boxes.size() < 60) {
                raf.seek(pos);
                long size = raf.readInt() & 0xFFFFFFFFL;
                byte[] typeBytes = new byte[4];
                raf.readFully(typeBytes);
                String type = new String(typeBytes, StandardCharsets.ISO_8859_1).trim();
                if (size == 1) {
                    size = raf.readLong();
                } else if (size == 0) {
                    size = length - pos;
                }
                boxes.add(type + "@" + pos + "+" + size);
                if (size < 8) {
                    boxes.add("非法长度中断");
                    break;
                }
                pos += size;
            }
        } catch (Exception e) {
            boxes.add("解析异常：" + e.getMessage());
        }
        return boxes;
    }

    private static void tryWrite(File sample) {
        try {
            File copy = new File(sample.getParentFile(), "copy-" + sample.getName());
            Files.copy(sample.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            AudioFile af = AudioFileIO.read(copy);
            af.getTag().setField(FieldKey.TITLE, "测试标题");
            AudioFileIO.write(af);
            log.info("  ✅ jaudiotagger 写入成功（{} 字节）", copy.length());
        } catch (Exception e) {
            log.error("  ❌ jaudiotagger 写入失败：{}", e.getMessage());
        }
    }

    private static File copyTo(File dir, File source, String name) throws Exception {
        File target = new File(dir, name);
        Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    private static long firstBoxPos(File file, String type) {
        Matcher matcher = BOX.matcher(String.join(",", topLevelBoxes(file)));
        while (matcher.find()) {
            if (type.equals(matcher.group(1))) {
                return Long.parseLong(matcher.group(2));
            }
        }
        return -1;
    }

    private static void corruptMdatType(File file, long mdatPos) throws Exception {
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.seek(mdatPos + 4);
            raf.write("zzzz".getBytes(StandardCharsets.ISO_8859_1));
        }
    }

    private static File makeCover(File dir) throws Exception {
        java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(300, 300, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics();
        g.setColor(java.awt.Color.ORANGE);
        g.fillRect(0, 0, 300, 300);
        g.dispose();
        File cover = new File(dir, "cover.jpg");
        javax.imageio.ImageIO.write(image, "jpg", cover);
        return cover;
    }

    private static List<Artwork> readArtworks(File file) {
        try {
            AudioFile af = AudioFileIO.read(file);
            return af.getTag() == null ? null : af.getTag().getArtworkList();
        } catch (Exception e) {
            return null;
        }
    }

    private static String head(List<String> boxes, int limit) {
        if (boxes.size() <= limit) {
            return String.join(", ", boxes);
        }
        return String.join(", ", boxes.subList(0, limit)) + " ...共 " + boxes.size() + " 个";
    }

    private static void cleanupDir(File dir) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (!file.delete()) {
                log.warn("清理失败：{}", file.getAbsolutePath());
            }
        }
        dir.delete();
    }

    /**
     * 调 JavaCV 自带（或 PATH 上）的 ffmpeg，成功返回 true
     */
    private static boolean ffmpeg(String... args) {
        String ffmpeg = Mp4TagFallback.ffmpegPath();
        if (ffmpeg == null) {
            return false;
        }
        try {
            List<String> command = new ArrayList<>();
            command.add(ffmpeg);
            command.add("-y");
            command.add("-v");
            command.add("error");
            command.addAll(List.of(args));
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            return process.waitFor() == 0;
        } catch (Exception e) {
            log.warn("ffmpeg 执行失败：{}", e.getMessage());
            return false;
        }
    }
}
