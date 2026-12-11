package com.sqmusicplus.v3.plug.apple.utils;

import com.sqmusicplus.v3.plug.apple.enums.AppleKeepMode;
import com.sqmusicplus.v3.plug.apple.enums.AppleTranscodeMode;
import com.sqmusicplus.v3.utils.DownloadUtils;
import com.sqmusicplus.v3.utils.SafeFileUtil;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * apple 下载后的重封装与转码
 * <p><b>为什么不用 {@code TranscodingUtils}</b>：它固定 {@code 2 声道 / 44100Hz}，
 * 24bit/48kHz 的 ALAC 会被强行重采样，无损直接变有损；而且它走的是 jave 的老 API，
 * 没法控制 map/元数据等参数。</p>
 * <p><b>为什么是"调进程"而不是 JavaCV 的 FrameGrabber/Recorder</b>：这里全部是
 * {@code -c copy} 或单声道参数直转，进程方式能精确控制，而且用的是 jar 里自带的
 * ffmpeg（{@link AppleStreamUtils#ffmpegPath()} → JavaCV {@code Loader.load}），
 * 不依赖机器上装没装 ffmpeg。容器/Windows 都验证过这条路径。</p>
 *
 * @author shang
 */
@Slf4j
public final class AppleTranscodeUtils {

    /**
     * 单次 ffmpeg 最长执行时间，超过就杀掉
     */
    private static final long TIMEOUT_MINUTES = 10;

    /**
     * ffmpeg 路径是否已打过日志（只打一次）
     */
    private static volatile boolean FFMPEG_LOGGED = false;

    private AppleTranscodeUtils() {
    }

    /**
     * 把分片 MP4 重封装成普通 m4a
     * <p>为什么要这一步：Apple 下回来的是 {@code iso5} 分片 MP4（moof/mvex），
     * jaudiotagger 往这种结构里写标签很容易把 moov 写坏；重封装后是标准
     * {@code ftyp+moov+mdat}，标签、封面、进度拖动都正常，而且 {@code -c copy} 不改变音频数据。</p>
     *
     * @param source 分片 MP4
     * @return 重封装后的文件；ffmpeg 不可用时返回 null（调用方继续用原文件）
     * @throws IOException 重封装失败
     */
    public static File remuxToStandardM4a(File source) throws IOException {
        String ffmpeg = AppleStreamUtils.ffmpegPath();
        if (StringUtils.isBlank(ffmpeg)) {
            AppleDownloadTrace.warn("找不到 JavaCV 内置 ffmpeg，跳过分片 MP4 重封装：{}", source.getName());
            return null;
        }
        logFfmpegOnce(ffmpeg);
        File target = new File(source.getParentFile(), trimSuffix(source.getName()) + "_std.m4a");
        AppleDownloadTrace.info("开始重封装：{}（{} 字节）→ {}，参数 -c:a copy -movflags +faststart",
                source.getName(), source.length(), target.getName());
        List<String> command = base(ffmpeg, source);
        command.add("-c:a");
        command.add("copy");
        command.add("-movflags");
        command.add("+faststart");
        command.add(target.getAbsolutePath());
        long start = System.nanoTime();
        if (!run(command, target)) {
            AppleDownloadTrace.error("重封装失败（ffmpeg 未成功），保留解密原文件：{}", source.getName());
            //失败时可能已经写了半截目标文件，必须删掉，否则临时目录里会堆 200MB 的残缺 m4a
            SafeFileUtil.safeDelete(target);
            return null;
        }
        AppleDownloadTrace.info("重封装完成：{}，{} 字节（原 {} 字节），耗时 {}ms，moof/mvex 已展开成标准 moov",
                target.getName(), target.length(), source.length(), (System.nanoTime() - start) / 1_000_000L);
        return target;
    }

    /**
     * 转 flac（无损源就是无损换壳，有损源是"假无损"，只换来兼容性）
     *
     * @param source 源文件（m4a）
     * @param target 目标文件（.flac）
     * @return 目标文件
     * @throws IOException 转码失败
     */
    public static File toFlac(File source, File target) throws IOException {
        String ffmpeg = requireFfmpeg();
        logFfmpegOnce(ffmpeg);
        AppleDownloadTrace.info("开始转 FLAC：{}（{} 字节）→ {}（压缩级别 5）",
                source.getName(), source.length(), target.getName());
        List<String> command = base(ffmpeg, source);
        command.add("-c:a");
        command.add("flac");
        command.add("-compression_level");
        command.add("5");
        command.add(target.getAbsolutePath());
        long start = System.nanoTime();
        runOrThrow(command, target);
        AppleDownloadTrace.info("转 FLAC 完成：{}，{} 字节（源 {} 字节），耗时 {}ms",
                target.getName(), target.length(), source.length(), (System.nanoTime() - start) / 1_000_000L);
        return target;
    }

    /**
     * 转 mp3
     *
     * @param source     源文件
     * @param target     目标文件（.mp3）
     * @param bitRateKbps 目标码率（128/192/256/320）
     * @return 目标文件
     * @throws IOException 转码失败
     */
    public static File toMp3(File source, File target, int bitRateKbps) throws IOException {
        String ffmpeg = requireFfmpeg();
        logFfmpegOnce(ffmpeg);
        int kbps = normalizeMp3BitRate(bitRateKbps);
        AppleDownloadTrace.info("开始转 MP3：{}（{} 字节）→ {}（请求 {}k，归一到 {}k，多声道强制降到 2 声道）",
                source.getName(), source.length(), target.getName(), bitRateKbps, kbps);
        //mp3 只支持 1/2 声道：Atmos / Dolby 5.1 源不降混的话 libmp3lame 直接报
        //"Specified channel layout '5.1' is not supported"，整首歌会退回 m4a（这就是高音质总是 m4a 的原因）
        List<String> command = base(ffmpeg, source);
        command.add("-ac");
        command.add("2");
        command.add("-c:a");
        command.add("libmp3lame");
        command.add("-b:a");
        command.add(kbps + "k");
        command.add(target.getAbsolutePath());
        long start = System.nanoTime();
        try {
            runOrThrow(command, target);
        } catch (IOException e) {
            //个别构建没编 libmp3lame，退回内置 mp3 编码器（音质差一些但不至于整单失败）
            AppleDownloadTrace.warn("libmp3lame 不可用（{}），改用内置 mp3 编码器重试", e.getMessage());
            List<String> fallback = base(ffmpeg, source);
            fallback.add("-ac");
            fallback.add("2");
            fallback.add("-c:a");
            fallback.add("mp3");
            fallback.add("-b:a");
            fallback.add(kbps + "k");
            fallback.add(target.getAbsolutePath());
            runOrThrow(fallback, target);
        }
        AppleDownloadTrace.info("转 MP3 完成：{}，{} 字节（源 {} 字节），耗时 {}ms",
                target.getName(), target.length(), source.length(), (System.nanoTime() - start) / 1_000_000L);
        return target;
    }

    /**
     * 码率归一到 mp3 的标准档位，避免 ffmpeg 收到 2000k 这种离谱值
     *
     * @param kbps 期望码率
     * @return 128 / 192 / 256 / 320
     */
    public static int normalizeMp3BitRate(int kbps) {
        if (kbps >= 320) {
            return 320;
        }
        if (kbps >= 256) {
            return 256;
        }
        if (kbps >= 192) {
            return 192;
        }
        return 128;
    }

    /**
     * 按源码率决定 mp3 码率：AAC 128 就转 128，256 就转 256；HE-AAC 的核心码率只有 64 左右，给 160 更接近实际听感
     *
     * @param codec        编码器（alac / alac-hires / aac / aac-he / ac3 ...）
     * @param sourceBitKbps 档位码率（PlugBrType.bit）
     * @return mp3 码率
     */
    public static int mp3BitRateFor(String codec, int sourceBitKbps) {
        String c = codec == null ? "" : codec.toLowerCase();
        if ("aac-he".equals(c)) {
            //HE-AAC 的 64 是"折算到全带宽"的值，实际核心码率更低，转 160 听感更接近
            return sourceBitKbps >= 160 ? 192 : 160;
        }
        if (c.startsWith("alac")) {
            return 320;
        }
        return normalizeMp3BitRate(sourceBitKbps);
    }

    /**
     * 把解密结果放到最终位置，并按配置决定是否转码
     * <p>目标后缀规则由 {@link #resolveExtension} 决定。转码失败不抛异常，退回 m4a，
     * 避免"能下的歌因为转码挂了"。</p>
     *
     * @param decrypted     解密并重封装后的临时 m4a（会被移动或删除）
     * @param targetM4a     目标路径（.m4a，后缀由 PlugBrType.type 决定）
     * @param sourceBitKbps 源码率档位（决定 mp3 目标码率）
     * @param codec         实际编码器
     * @param keepMode      文件保留方式
     * @param transcodeMode 转码配置
     * @return 最终落盘的音频文件（m4a / flac / mp3）
     * @throws IOException 落盘失败
     */
    public static File store(File decrypted, File targetM4a, int sourceBitKbps, String codec,
                             AppleKeepMode keepMode, AppleTranscodeMode transcodeMode) throws IOException {
        String ext = resolveExtension(keepMode, transcodeMode, codec);
        File parent = targetM4a.getParentFile();
        AppleDownloadTrace.info("落盘决策：keepMode={}，transcodeMode={}，codec={}，档位码率={}kbps → 容器 .{}",
                keepMode, transcodeMode, codec, sourceBitKbps, ext);
        AppleDownloadTrace.info("目标路径：{}（目录已存在={}）", targetM4a.getAbsolutePath(),
                parent != null && parent.exists());

        if ("m4a".equals(ext)) {
            long moveStart = System.nanoTime();
            moveTo(decrypted, targetM4a);
            AppleDownloadTrace.info("落盘完成（未转码）：{}，{} 字节（{}MB），移动耗时 {}ms",
                    targetM4a.getAbsolutePath(), targetM4a.length(), targetM4a.length() / 1024 / 1024,
                    (System.nanoTime() - moveStart) / 1_000_000L);
            return targetM4a;
        }

        File transcoded = finalFile(targetM4a, ext);
        try {
            long transcodeStart = System.nanoTime();
            if ("flac".equals(ext)) {
                toFlac(decrypted, transcoded);
            } else {
                toMp3(decrypted, transcoded, mp3BitRateFor(codec, sourceBitKbps));
            }
            AppleDownloadTrace.mark("转码总耗时", transcodeStart);
            if (!transcoded.isFile() || transcoded.length() < 100_000L) {
                //flac/mp3 不是 MP4，这里只做体积兜底；结构由 ffmpeg 退出码保证
                throw new IOException("转码产物异常：" + transcoded.getName() + "，" + transcoded.length() + " 字节");
            }
        } catch (Exception e) {
            //转码失败不该让整首歌前功尽弃，退回 m4a
            AppleDownloadTrace.warn("转码 {} 失败（{}），回退为 m4a，不影响歌曲可用性", ext, e.getMessage(), e);
            SafeFileUtil.safeDelete(transcoded);
            moveTo(decrypted, targetM4a);
            AppleDownloadTrace.info("回退落盘：{}，{} 字节", targetM4a.getAbsolutePath(), targetM4a.length());
            return targetM4a;
        }

        if (keepMode == AppleKeepMode.BOTH) {
            moveTo(decrypted, targetM4a);
            AppleDownloadTrace.info("保留原始文件：{}，{} 字节（标签只写在转码文件上）",
                    targetM4a.getAbsolutePath(), targetM4a.length());
        } else {
            AppleDownloadTrace.info("仅保留转码文件，删除解密中间产物：{}", decrypted.getName());
            SafeFileUtil.safeDelete(decrypted);
            //历史配置（仅原始文件）留下的同名 m4a 也要清掉，否则目录里会同时躺着 m4a 与 flac/mp3
            if (targetM4a.isFile() && targetM4a.length() > 0) {
                AppleDownloadTrace.info("删除历史遗留的 m4a：{}，{} 字节", targetM4a.getAbsolutePath(), targetM4a.length());
                SafeFileUtil.safeDelete(targetM4a);
            }
        }
        AppleDownloadTrace.info("落盘完成（已转码）：{}，{} 字节（{}MB）",
                transcoded.getAbsolutePath(), transcoded.length(), transcoded.length() / 1024 / 1024);
        return transcoded;
    }

    /**
     * 按目标后缀算出真实落盘路径（与 targetM4a 同目录、同主名）
     *
     * @param targetM4a 模板算出来的 .m4a 目标路径
     * @param ext       目标后缀（m4a / flac / mp3）
     * @return 最终文件
     */
    public static File finalFile(File targetM4a, String ext) {
        if (targetM4a == null) {
            return null;
        }
        String name = targetM4a.getName();
        if (extensionOf(name).equalsIgnoreCase(ext)) {
            return targetM4a;
        }
        return new File(targetM4a.getParentFile(), trimSuffix(name) + "." + ext);
    }

    /**
     * 取文件名后缀（小写，不含点）
     *
     * @param name 文件名
     * @return 后缀，没有则空串
     */
    public static String extensionOf(String name) {
        int idx = name == null ? -1 : name.lastIndexOf('.');
        return idx > 0 ? name.substring(idx + 1).toLowerCase() : "";
    }

    /**
     * 把 m4a 的 stsd sample entry 翻成"编码器"名字，和 {@link AppleStreamUtils} 里的 codec 命名保持一致
     * <p>已经下载好、只想换个容器的场景拿不到清单，只能从文件里的 sample entry 反推：
     * alac→无损，mp4a→AAC，ac-3/ec-3→杜比（多声道）。</p>
     *
     * @param sampleEntry stsd 里的 4 字节格式码
     * @return alac / aac / ac3 / atmos / 原值小写；取不到返回空串
     */
    public static String codecOfSampleEntry(String sampleEntry) {
        if (StringUtils.isBlank(sampleEntry)) {
            return "";
        }
        switch (sampleEntry.toLowerCase()) {
            case "alac":
                return "alac";
            case "mp4a":
                return "aac";
            case "ac-3":
                return "ac3";
            case "ec-3":
                return "atmos";
            default:
                return sampleEntry.toLowerCase();
        }
    }

    /**
     * 复用已经存在的 m4a：只换容器，不重新下载
     * <p>场景：以前按「仅原始文件」下过一堆 m4a，后来把配置改成 flac/mp3。
     * 直接删掉重下要再走一遍清单/解密（高解析一首 200MB），本地 ffmpeg 转一下几秒钟就够，
     * 而且 ALAC→FLAC 是无损换壳，不存在二次损失。</p>
     * <p>源文件<b>不删</b>：它是用户既有资产，不是本轮的临时产物；配置「仅转码文件」只约束新下载的中间文件。</p>
     *
     * @param source        已存在的 m4a
     * @param targetM4a     模板算出来的目标路径
     * @param sourceBitKbps 档位码率（决定 mp3 码率）
     * @param codec         从 sample entry 反推的编码器
     * @param keepMode      保留方式
     * @param mode          转码配置
     * @return 转码产物；不需要转 / 转码失败返回 null（调用方继续走正常下载）
     */
    public static File convertExisting(File source, File targetM4a, int sourceBitKbps, String codec,
                                       AppleKeepMode keepMode, AppleTranscodeMode mode) {
        if (source == null || !source.isFile() || source.length() == 0 || targetM4a == null) {
            return null;
        }
        String ext = resolveExtension(keepMode, mode, codec);
        if ("m4a".equals(ext)) {
            return null;
        }
        File transcoded = finalFile(targetM4a, ext);
        if (transcoded == null || transcoded.getAbsolutePath().equals(source.getAbsolutePath())) {
            return null;
        }
        AppleDownloadTrace.info("复用已存在的 m4a 做本地转码：{}（{} 字节，codec={}）→ {}",
                source.getName(), source.length(), codec, transcoded.getName());
        try {
            long start = System.nanoTime();
            if ("flac".equals(ext)) {
                toFlac(source, transcoded);
            } else {
                toMp3(source, transcoded, mp3BitRateFor(codec, sourceBitKbps));
            }
            if (!transcoded.isFile() || transcoded.length() < 100_000L) {
                throw new IOException("转码产物异常：" + transcoded.getName() + "，" + transcoded.length() + " 字节");
            }
            AppleDownloadTrace.info("本地复用转码完成：{}，{} 字节（{}MB），耗时 {}ms；原 m4a 保留未删除",
                    transcoded.getName(), transcoded.length(), transcoded.length() / 1024 / 1024,
                    (System.nanoTime() - start) / 1_000_000L);
            return transcoded;
        } catch (Exception e) {
            AppleDownloadTrace.warn("复用 m4a 转 {} 失败（{}），改为重新下载", ext, e.getMessage(), e);
            SafeFileUtil.safeDelete(transcoded);
            return null;
        }
    }

    /**
     * ffmpeg 可执行文件只在第一次用到时打一行，避免每首歌重复刷屏
     *
     * @param ffmpeg ffmpeg 路径
     */
    private static void logFfmpegOnce(String ffmpeg) {
        if (FFMPEG_LOGGED) {
            return;
        }
        FFMPEG_LOGGED = true;
        AppleDownloadTrace.info("ffmpeg 可执行文件：{}（JavaCV 内置，不依赖系统安装）", ffmpeg);
    }

    /**
     * 移动文件，父目录不存在就先建
     *
     * @param source 源文件
     * @param target 目标文件
     * @throws IOException 移动失败
     */
    private static void moveTo(File source, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        DownloadUtils.moveToTarget(source, target);
    }

    /**
     * 决定最终落盘容器：m4a / flac / mp3
     * <p>保留方式是"仅原始"时一律不转码，这也是默认值，行为与改动前一致。</p>
     *
     * @param keepMode  文件保留方式
     * @param mode      转码配置
     * @param codec     实际编码器
     * @return 目标后缀（不含点）
     */
    public static String resolveExtension(AppleKeepMode keepMode, AppleTranscodeMode mode, String codec) {
        if (keepMode == null || keepMode == AppleKeepMode.ORIGINAL) {
            return "m4a";
        }
        if (mode == null || mode == AppleTranscodeMode.NONE) {
            return "m4a";
        }
        switch (mode) {
            case FLAC:
                return "flac";
            case MP3:
                return "mp3";
            default:
                return autoExtension(codec);
        }
    }

    /**
     * 按源码率自动选：无损→flac，有损→mp3，多声道→flac（保住环绕，丢了 Atmos 对象）
     * <p>以前 ac3/atmos 直接返回 m4a，用户选「自动」时高音质反而拿到 m4a 而不是 flac，
     * 看着像转码没生效。FLAC 最多支持 8 声道，5.1/7.1 可以原样装进去；
     * 只是 Atmos 的对象层在解码时就被丢掉了，落盘的是 5.1/7.1 核心，这点在文档里写明。</p>
     *
     * @param codec 编码器
     * @return 目标后缀
     */
    public static String autoExtension(String codec) {
        String c = codec == null ? "" : codec.toLowerCase();
        if (c.startsWith("alac")) {
            return "flac";
        }
        if (c.startsWith("aac")) {
            return "mp3";
        }
        if (c.startsWith("atmos") || c.startsWith("ac3") || c.startsWith("ac-3") || c.startsWith("ec-3")) {
            //多声道：flac 能装 5.1/7.1，mp3 只能 2 声道，所以走 flac
            return "flac";
        }
        return "m4a";
    }

    /**
     * 组装公共参数：只取第一条音轨，丢掉原元数据（标签由框架随后统一写）
     * <p>返回的命令<b>不含输出文件</b>，由调用方在最后追加，方便插编码参数。</p>
     *
     * @param ffmpeg ffmpeg 路径
     * @param source 源文件
     * @return 命令列表
     */
    private static List<String> base(String ffmpeg, File source) {
        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-hide_banner");
        command.add("-loglevel");
        command.add("error");
        command.add("-y");
        command.add("-i");
        command.add(source.getAbsolutePath());
        command.add("-map");
        command.add("0:a:0");
        command.add("-map_metadata");
        command.add("-1");
        return command;
    }

    private static String requireFfmpeg() throws IOException {
        String ffmpeg = AppleStreamUtils.ffmpegPath();
        if (StringUtils.isBlank(ffmpeg)) {
            throw new IOException("找不到 JavaCV 内置 ffmpeg，无法转码");
        }
        return ffmpeg;
    }

    private static void runOrThrow(List<String> command, File target) throws IOException {
        if (target.exists() && !target.delete()) {
            throw new IOException("旧输出文件删不掉：" + target.getAbsolutePath());
        }
        if (!run(command, target)) {
            throw new IOException("ffmpeg 执行失败：" + String.join(" ", command));
        }
    }

    /**
     * 跑 ffmpeg，成功（退出码 0 且产出非空文件）返回 true
     *
     * @param command 命令
     * @param target  期望产出的文件
     * @return 是否成功
     */
    private static boolean run(List<String> command, File target) {
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        AppleDownloadTrace.info("执行 ffmpeg：{}", String.join(" ", command));
        long start = System.nanoTime();
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            String output;
            try (InputStream input = process.getInputStream()) {
                output = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
            long cost = (System.nanoTime() - start) / 1_000_000L;
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                AppleDownloadTrace.error("ffmpeg 超时（{} 分钟）被终止，输出：{}", TIMEOUT_MINUTES, tail(output));
                return false;
            }
            if (process.exitValue() != 0) {
                AppleDownloadTrace.error("ffmpeg 退出码 {}，耗时 {}ms，命令：{}，输出：{}",
                        process.exitValue(), cost, String.join(" ", command), tail(output));
                return false;
            }
            if (!target.isFile() || target.length() == 0) {
                AppleDownloadTrace.error("ffmpeg 返回 0 但没有产出文件：{}，输出：{}",
                        target.getAbsolutePath(), tail(output));
                return false;
            }
            AppleDownloadTrace.debug("ffmpeg 成功：退出码 0，耗时 {}ms，产出 {} 字节{}", cost, target.length(),
                    StringUtils.isBlank(output) ? "" : "，输出：" + tail(output));
            return true;
        } catch (IOException e) {
            AppleDownloadTrace.error("ffmpeg 启动失败：{}，命令：{}", e.getMessage(),
                    String.join(" ", command), e);
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            AppleDownloadTrace.warn("ffmpeg 执行被中断，命令：{}", String.join(" ", command));
            SafeFileUtil.safeDelete(target);
            return false;
        }
    }

    private static String tail(String text) {
        if (StringUtils.isBlank(text)) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= 800 ? trimmed : trimmed.substring(trimmed.length() - 800);
    }

    private static String trimSuffix(String name) {
        int idx = name.lastIndexOf('.');
        return idx > 0 ? name.substring(0, idx) : name;
    }
}
