package com.sqmusicplus.v3.utils;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * m4a/mp4 标签兜底：jaudiotagger 写不了的时候交给 ffmpeg 重写容器
 * <p>
 * jaudiotagger 2.0.3 的 {@code Mp4TagWriter} 在写之前会重新扫一遍<b>临时文件</b>的顶层盒子，
 * 只要扫不到 {@code mdat} 就抛
 * {@code CannotReadException: Unable to determine start of audio in file}
 * （对应 {@code Mp4AtomTree.buildTree} 的 {@code mdatNode == null}）。
 * 触发条件基本都是容器结构不标准：分片没完全展开、盒子长度越界、moov 里 chunk 偏移对不上。
 * 这种情况下调标签库只会把整首歌耗在一次注定失败的 200MB 复制上（实测 114 秒），
 * 而 ffmpeg 是流式重建容器，同样的文件它能重新写出 {@code ftyp+moov+mdat}。
 * </p>
 * <p>
 * 所以策略是：<b>先体检</b>（{@link #hasLocatableMdat}），结构不对就别浪费 I/O，
 * 直接让 ffmpeg 一遍过写出标准 m4a 顺便把标签/封面写进去；结构正常时仍然走 jaudiotagger，
 * 它比 ffmpeg 快（能原地扩 {@code free}，不用整份复制）。
 * </p>
 *
 * @author shang
 */
@Slf4j
public final class Mp4TagFallback {

    /**
     * 单次 ffmpeg 最长执行时间：200MB 的 alac 在慢盘上 -c copy 也要几十秒
     */
    private static final long FFMPEG_TIMEOUT_SECONDS = 300L;

    /**
     * ffmpeg 路径只缓存<b>成功</b>的结果
     * <p>失败不能缓存：JavaCV 首次 {@code Loader.load} 要把本地库解压到缓存目录，多路下载并发时
     * 有可能解压竞争失败一次。早期版本把 null 也缓存了，于是整个进程生命周期里 m4a 兜底全部失效
     * （日志表现为"标签库写入失败"，但明明 Apple 解密/重封装都在用 ffmpeg）。</p>
     */
    private static volatile String ffmpegCache;

    private Mp4TagFallback() {
    }

    /**
     * 取 ffmpeg 可执行文件：JavaCV 内置 → 系统属性 {@code ffmpeg.path} / 环境变量 {@code FFMPEG_PATH}
     * → PATH → 常见安装位置
     *
     * @return 可执行文件路径；都拿不到返回 null（下次调用会重新尝试）
     */
    public static String ffmpegPath() {
        String cached = ffmpegCache;
        if (cached != null) {
            return cached;
        }
        synchronized (Mp4TagFallback.class) {
            if (ffmpegCache != null) {
                return ffmpegCache;
            }
            String resolved = loadJavaCvFfmpeg();
            if (resolved == null) {
                resolved = configuredPath();
            }
            if (resolved == null) {
                resolved = findOnPath();
            }
            if (resolved == null) {
                resolved = findCommonLocation();
            }
            if (resolved != null) {
                ffmpegCache = resolved;
                log.info("m4a 标签写入使用 ffmpeg：{}", resolved);
            } else {
                log.warn("没找到可用的 ffmpeg，m4a 只能退回标签库（大文件可能写不进标签）");
            }
            return resolved;
        }
    }

    /**
     * JavaCV 自带的 ffmpeg：解压缓存目录并发访问时可能失败一次，重试几次
     */
    private static String loadJavaCvFfmpeg() {
        // 统一走 FfmpegLocator：JavaCV → JAVE 内置 → 配置 → PATH → 常见位置。
        // JavaCV 在 Spring Boot fat jar 下无法提取 .so（no jniavdevice in java.library.path），
        // JAVE 从 classpath 解压独立可执行文件，不依赖 java.library.path，可兜底。
        return FfmpegLocator.ffmpegPath();
    }

    /**
     * 手工指定：{@code -Dffmpeg.path=...} 或环境变量 {@code FFMPEG_PATH}
     */
    private static String configuredPath() {
        for (String candidate : new String[]{System.getProperty("ffmpeg.path"), System.getenv("FFMPEG_PATH")}) {
            if (candidate != null && !candidate.isBlank()) {
                File file = new File(candidate.trim());
                if (file.isFile()) {
                    return file.getAbsolutePath();
                }
                log.warn("配置的 ffmpeg 不存在：{}", candidate);
            }
        }
        return null;
    }

    private static String findOnPath() {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return null;
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String exe = windows ? "ffmpeg.exe" : "ffmpeg";
        for (String dir : pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) {
                continue;
            }
            File candidate = new File(dir, exe);
            if (candidate.isFile()) {
                return candidate.getAbsolutePath();
            }
        }
        return null;
    }

    /**
     * PATH 里没有时再找常见安装位置（容器、包管理器、自制软件）
     */
    private static String findCommonLocation() {
        String[] candidates = {
                "/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg", "/bin/ffmpeg",
                "/opt/homebrew/bin/ffmpeg", "/opt/local/bin/ffmpeg", "/snap/bin/ffmpeg",
                "C:/ffmpeg/bin/ffmpeg.exe", "D:/ffmpeg/bin/ffmpeg.exe", "D:/SDK/ffmpeg/bin/ffmpeg.exe"
        };
        for (String candidate : candidates) {
            File file = new File(candidate);
            if (file.isFile()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    /**
     * 顶层盒子的可读描述，用于失败时定位容器问题
     *
     * @param file 音频文件
     * @return 形如 {@code ftyp@0+32, moov@32+141460, mdat@148213+6606747}
     */
    public static String inspect(File file) {
        List<String> boxes = new ArrayList<>();
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long pos = 0;
            while (pos + 8 <= length && boxes.size() < 40) {
                raf.seek(pos);
                long size = raf.readInt() & 0xFFFFFFFFL;
                byte[] typeBytes = new byte[4];
                raf.readFully(typeBytes);
                String type = new String(typeBytes, StandardCharsets.ISO_8859_1).trim();
                if (size == 1) {
                    size = raf.readLong();
                } else if (size == 0) {
                    //size=0 表示这个盒子一直延续到文件末尾
                    size = length - pos;
                }
                boxes.add(type + "@" + pos + "+" + size);
                if (size < 8) {
                    boxes.add("非法长度中断");
                    break;
                }
                pos += size;
            }
            if (pos < length) {
                boxes.add("尾部剩余" + (length - pos) + "字节未解析");
            }
        } catch (Exception e) {
            boxes.add("解析异常:" + e.getMessage());
        }
        return String.join(", ", boxes);
    }

    /**
     * 容器里能否定位到音频数据（顶层要有长度合法的 mdat）
     * <p>jaudiotagger 写标签的前提就是这一条；不满足时它会先复制整份文件再报错，纯浪费。</p>
     *
     * @param file m4a/mp4 文件
     * @return true 表示顶层有长度合法、不越界的 mdat
     */
    public static boolean hasLocatableMdat(File file) {
        if (file == null || !file.isFile() || file.length() < 16) {
            return false;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long pos = 0;
            while (pos + 8 <= length) {
                raf.seek(pos);
                long size = raf.readInt() & 0xFFFFFFFFL;
                byte[] typeBytes = new byte[4];
                raf.readFully(typeBytes);
                String type = new String(typeBytes, StandardCharsets.ISO_8859_1).trim();
                if (size == 1) {
                    if (pos + 16 > length) {
                        return false;
                    }
                    size = raf.readLong();
                } else if (size == 0) {
                    size = length - pos;
                }
                if (size < 8) {
                    return false;
                }
                //盒子声称的长度超出文件实际长度，说明文件被截断，后面的偏移全不可信
                if (pos + size > length) {
                    return false;
                }
                if ("mdat".equals(type)) {
                    return size > 8;
                }
                pos += size;
            }
        } catch (Exception e) {
            log.warn("m4a 容器体检失败：{}，{}", file.getName(), e.toString());
            return false;
        }
        return false;
    }

    /**
     * 用 ffmpeg 重写容器并写入标签/封面
     * <p>一次 {@code -c copy} 同时完成：修容器（重建成标准 moov+mdat、+faststart）、写元数据、挂封面。
     * 音频码流不重新编码，alac 无损不会被破坏。</p>
     *
     * @param file    目标文件（会被原地替换）
     * @param meta    元数据
     * @param cover   封面图，可为 null
     * @param ffmpeg  ffmpeg 可执行文件路径
     * @return true 表示重写成功；false 表示失败且原文件未被破坏
     */
    public static boolean rewrite(File file, Mp4Meta meta, File cover, String ffmpeg) {
        if (file == null || !file.isFile() || ffmpeg == null || ffmpeg.isBlank()) {
            return false;
        }
        //ffmpeg 是整份重写：目标文件 + 原文件要同时存在，空间不够会在中途失败，提前说清楚
        long need = file.length() + 32L * 1024 * 1024;
        long free = file.getParentFile() == null ? 0 : file.getParentFile().getUsableSpace();
        if (free > 0 && free < need) {
            log.error("磁盘空间不足，跳过 ffmpeg 写标签：{}，需要约 {}MB，剩余 {}MB",
                    file.getName(), need / 1024 / 1024, free / 1024 / 1024);
            return false;
        }
        File tmp = new File(file.getParentFile(), file.getName() + ".ffmpeg-tag.m4a");
        boolean hasCover = cover != null && cover.isFile() && cover.length() > 0;
        //原文件里有封面、这次没给新封面时，要把旧封面带过来（否则重写会把封面弄丢）
        boolean keepOldCover = !hasCover && hasCoverAtom(file);
        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-y");
        command.add("-v");
        command.add("error");
        command.add("-i");
        command.add(file.getAbsolutePath());
        if (hasCover) {
            command.add("-i");
            command.add(cover.getAbsolutePath());
        }
        command.add("-map");
        command.add("0:a");
        if (hasCover) {
            command.add("-map");
            command.add("1:v");
        } else if (keepOldCover) {
            command.add("-map");
            command.add("0:v");
        }
        //音频一律不重编码；封面统一转成 mjpeg 并标成 attached_pic，播放器才会当封面而不是视频轨
        command.add("-c");
        command.add("copy");
        if (hasCover) {
            command.add("-c:v:0");
            command.add("mjpeg");
            command.add("-disposition:v:0");
            command.add("attached_pic");
        } else if (keepOldCover) {
            command.add("-disposition:v:0");
            command.add("attached_pic");
        }
        addMeta(command, "title", meta.title());
        addMeta(command, "album", meta.album());
        addMeta(command, "artist", meta.artists());
        addMeta(command, "album_artist", meta.albumArtist());
        addMeta(command, "date", meta.year());
        addMeta(command, "genre", meta.genre());
        addMeta(command, "track", meta.track());
        addMeta(command, "disc", meta.disc());
        addMeta(command, "comment", meta.comment());
        addMeta(command, "lyrics", meta.lyrics());
        command.add("-movflags");
        command.add("+faststart");
        command.add(tmp.getAbsolutePath());

        long start = System.nanoTime();
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            String output;
            try (InputStream in = process.getInputStream()) {
                output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!process.waitFor(FFMPEG_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                log.error("ffmpeg 重写容器超时（{}s）：{}", FFMPEG_TIMEOUT_SECONDS, file.getName());
                deleteQuietly(tmp);
                return false;
            }
            if (process.exitValue() != 0 || !tmp.isFile() || tmp.length() < 1024) {
                log.error("ffmpeg 重写容器失败，退出码 {}：{}，输出：{}",
                        process.exitValue(), file.getName(), head(output));
                deleteQuietly(tmp);
                return false;
            }
            //输出必须还是个能定位到音频的容器，且体积不该比原文件小一大截（-c copy 不重编码）
            if (!hasLocatableMdat(tmp) || tmp.length() < file.length() * 9 / 10) {
                log.error("ffmpeg 输出不合法（{} 字节，原 {} 字节），保留原文件：{}，盒子=[{}]",
                        tmp.length(), file.length(), file.getName(), inspect(tmp));
                deleteQuietly(tmp);
                return false;
            }
            replaceAtomically(file, tmp);
            log.info("ffmpeg 写标签成功：{}，{} 字节，耗时 {}ms（封面={}，沿用旧封面={}）",
                    file.getName(), file.length(), (System.nanoTime() - start) / 1_000_000L, hasCover, keepOldCover);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            deleteQuietly(tmp);
            return false;
        } catch (Exception e) {
            log.error("ffmpeg 重写容器异常：{}", file.getName(), e);
            deleteQuietly(tmp);
            return false;
        }
    }

    /**
     * 文件里有没有封面（{@code covr} 只在 moov 的 ilst 里出现，直接搜字节即可）
     */
    private static boolean hasCoverAtom(File file) {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long pos = 0;
            while (pos + 8 <= length) {
                raf.seek(pos);
                long size = raf.readInt() & 0xFFFFFFFFL;
                byte[] typeBytes = new byte[4];
                raf.readFully(typeBytes);
                String type = new String(typeBytes, StandardCharsets.ISO_8859_1);
                if (size == 1) {
                    if (pos + 16 > length) {
                        return false;
                    }
                    size = raf.readLong();
                } else if (size == 0) {
                    size = length - pos;
                }
                if (size < 8 || pos + size > length) {
                    return false;
                }
                if ("moov".equals(type)) {
                    long body = pos + 8;
                    long limit = pos + size;
                    byte[] buffer = new byte[64 * 1024];
                    //滑窗找 covr：只在 moov 里，4 字节标识跨 buffer 边界也不会漏
                    byte[] window = new byte[4];
                    int filled = 0;
                    while (body < limit) {
                        int read = raf.read(buffer, 0, (int) Math.min(buffer.length, limit - body));
                        if (read <= 0) {
                            break;
                        }
                        for (int i = 0; i < read; i++) {
                            if (filled < 4) {
                                window[filled++] = buffer[i];
                            } else {
                                window[0] = window[1];
                                window[1] = window[2];
                                window[2] = window[3];
                                window[3] = buffer[i];
                            }
                            if (filled == 4 && window[0] == 'c' && window[1] == 'o'
                                    && window[2] == 'v' && window[3] == 'r') {
                                return true;
                            }
                        }
                        body += read;
                    }
                    return false;
                }
                pos += size;
            }
        } catch (Exception e) {
            log.debug("检查封面失败：{}", e.toString());
        }
        return false;
    }

    /**
     * 清理同目录下标签库留下的残缺临时文件
     * <p>jaudiotagger 的 {@code AudioFileWriter} 用 {@code 文件名.replace('.','_')+随机数+".tmp"}
     * 把整份音频复制到<b>歌曲所在目录</b>再改；进程被强杀或删除失败时，这些几百 MB 的
     * {@code xxx_m4a1234567.tmp} 会一直躺在音乐目录里。这里只认这个命名，且只清 10 分钟前的，
     * 不会碰到正在写的那份。</p>
     *
     * @param file 正在处理的音频文件
     */
    public static void deleteStaleTagTemp(File file) {
        if (file == null || file.getParentFile() == null) {
            return;
        }
        String prefix = file.getName().replace('.', '_');
        File[] siblings = file.getParentFile().listFiles();
        if (siblings == null) {
            return;
        }
        long deadline = System.currentTimeMillis() - 10 * 60 * 1000L;
        for (File sibling : siblings) {
            if (sibling == null || !sibling.isFile()) {
                continue;
            }
            String name = sibling.getName();
            //自己换文件时留下的备份（原文件已经就位了，备份没用了）
            if (name.equals(file.getName() + ".tagbak")) {
                deleteQuietly(sibling);
                continue;
            }
            boolean sameFile = name.startsWith(prefix) && name.endsWith(".tmp");
            //换歌下载时也顺手把目录里更老的标签库残留清掉（只认同形态的命名）
            boolean anyTagTemp = name.endsWith(".tmp") && name.contains("_m4a")
                    && sibling.lastModified() < System.currentTimeMillis() - 60 * 60 * 1000L;
            if (!sameFile && !anyTagTemp) {
                continue;
            }
            if (sibling.lastModified() > deadline && !anyTagTemp) {
                continue;
            }
            long size = sibling.length();
            if (sibling.delete()) {
                log.info("清理标签库残留临时文件：{}（{}MB）", name, size / 1024 / 1024);
            }
        }
    }

    /**
     * 用新文件替换原文件
     * <p>同目录同分区优先 {@code ATOMIC_MOVE}+{@code REPLACE_EXISTING} 一步换掉：没有"原文件已挪走、
     * 新文件还没就位"的中间态。文件系统不支持原子替换时才退回"先备份再换"，失败可还原。</p>
     */
    private static void replaceAtomically(File file, File tmp) throws IOException {
        try {
            Files.move(tmp.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return;
        } catch (AtomicMoveNotSupportedException e) {
            log.debug("文件系统不支持原子替换，改用备份方式：{}", e.toString());
        } catch (IOException e) {
            //Windows 上目标被其它进程占用（播放器/杀软扫描）时也会失败，回退备份方式再试一次
            log.debug("原子替换失败，改用备份方式：{}", e.toString());
        }
        File backup = new File(file.getParentFile(), file.getName() + ".tagbak");
        deleteQuietly(backup);
        Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            deleteQuietly(backup);
        } catch (IOException e) {
            Files.move(backup.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            throw e;
        }
    }

    private static void addMeta(List<String> command, String key, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        command.add("-metadata");
        command.add(key + "=" + value.trim());
    }

    private static String head(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500) + "...";
    }

    private static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists() && !file.delete()) {
                log.warn("临时文件删不掉，留着让下次覆盖：{}", file.getAbsolutePath());
            }
        } catch (Exception ignored) {
            //清理失败不影响主流程
        }
    }

    /**
     * 写标签需要的元数据，字段含义与 {@code setMediaFileInfo} 入参一一对应
     *
     * @param title       标题
     * @param album       专辑
     * @param artists     艺术家（多值用 / 分隔）
     * @param albumArtist 专辑艺术家
     * @param year        年份
     * @param genre       流派
     * @param track       音轨号
     * @param disc        碟号
     * @param comment     备注
     * @param lyrics      歌词
     */
    public record Mp4Meta(String title, String album, String artists, String albumArtist, String year,
                          String genre, String track, String disc, String comment, String lyrics) {
    }
}
