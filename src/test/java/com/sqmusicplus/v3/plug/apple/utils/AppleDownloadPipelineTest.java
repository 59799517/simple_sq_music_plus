package com.sqmusicplus.v3.plug.apple.utils;

import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.plug.apple.enums.AppleKeepMode;
import com.sqmusicplus.v3.plug.apple.enums.AppleTranscodeMode;
import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * @Classname AppleDownloadPipelineTest
 * @Description apple 下载链路自测：文件结构校验 + 分片 MP4 重封装 + 转码 flac/mp3
 * <p>不联网。用 JavaCV 内置的 ffmpeg 现场生成一段 alac/m4a 当作"解密产物"，
 * 再走 {@link AppleDownloadValidator} 校验、{@link AppleTranscodeUtils} 重封装与转码。</p>
 * <p>运行方式：直接执行 main（本项目测试统一 main 风格）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/5
 * @Created by SQ
 */
@Slf4j
public class AppleDownloadPipelineTest {

    private static int passCount;
    private static int failCount;

    private static File workDir;

    public static void main(String[] args) throws Exception {
        workDir = Files.createTempDirectory("apple_pipeline_test_").toFile();
        log.info("临时目录：{}", workDir.getAbsolutePath());
        try {
            testTraceLogging();
            testSyntheticBoxes();
            testPlanValidation();
            testExtensionPolicy();
            testRealAlacFile();
            testTranscode();
            testConvertExisting();
            testStoreStaleM4aCleanup();
            testStoreOnRealSong();
            testRealSongIfPresent();
        } finally {
            deleteDir(workDir);
        }
        log.info("======================================");
        log.info("通过 {} 项，失败 {} 项", passCount, failCount);
        if (failCount > 0) {
            System.exit(1);
        }
    }

    /**
     * 下载日志跟踪器：标记格式、密钥脱敏、长文本缩略、阶段耗时、ThreadLocal 清理
     */
    private static void testTraceLogging() throws Exception {
        AppleDownloadTrace trace = AppleDownloadTrace.start("536115195", "日志测试");
        String tag = AppleDownloadTrace.tag();
        assertTrue("标记是 [apple-dl#...] 形式", tag.startsWith("[apple-dl#") && tag.endsWith("]"));
        assertTrue("标记带 adamId 尾号", tag.contains("5195"));
        AppleDownloadTrace.info("自测：这是一条 info 行（后续日志都应带同一个标记）");
        AppleDownloadTrace.stage("阶段一");
        Thread.sleep(15);
        AppleDownloadTrace.stage("阶段二");
        AppleDownloadTrace.warn("自测：这是一条 warn 行");

        String key = "0123456789abcdef0123456789abcdef";
        String masked = AppleDownloadTrace.secret("decryptionKey", key);
        assertTrue("脱敏结果不含密钥原文", !masked.contains(key));
        assertTrue("脱敏保留长度信息", masked.contains("len32") && masked.contains("hex"));
        assertTrue("同值哈希一致",
                AppleDownloadTrace.sha1Prefix(key).equals(AppleDownloadTrace.sha1Prefix(key)));
        assertTrue("异值哈希不同",
                !AppleDownloadTrace.sha1Prefix(key).equals(AppleDownloadTrace.sha1Prefix(key + "00")));

        assertTrue("abbr 压掉换行", !AppleDownloadTrace.abbr("a\nb\r\nc", 100).contains("\n"));
        assertTrue("abbr 截断超长文本", AppleDownloadTrace.abbr("x".repeat(2000), 10).length() < 200);

        AppleDownloadTrace.summary(true);
        trace.close();
        assertTrue("close 后 ThreadLocal 已清理", AppleDownloadTrace.current() == null);
        assertTrue("无跟踪器时前缀降级为 [apple-dl]", "[apple-dl]".equals(AppleDownloadTrace.tag()));
    }

    /**
     * 纯内存构造 MP4 box，验证解析器（不依赖 ffmpeg）
     */
    private static void testSyntheticBoxes() throws Exception {
        byte[] alac = buildMp4("alac", 44100, 441000L);
        File alacFile = write("synthetic_alac.m4a", alac);
        AppleDownloadValidator.Info info = AppleDownloadValidator.readInfo(alacFile);
        assertTrue("解析 stsd=alac", "alac".equals(info.getSampleEntry()));
        assertTrue("解析 moov 存在", info.isHasMoov());
        assertTrue("解析时长 10000ms（441000/44100）", info.getDurationMs() == 10_000L);
        assertTrue("非分片", !info.isFragmented());

        byte[] enca = buildMp4("enca", 44100, 441000L);
        File encaFile = write("synthetic_enca.m4a", enca);
        assertThrows("stsd=enca 必须被拦下", () -> AppleDownloadValidator.validateFile(encaFile, null, null));

        byte[] frag = buildMp4("alac", 44100, 441000L);
        File fragFile = write("synthetic_frag.m4a", concat(frag, box("moof", new byte[8])));
        assertTrue("识别分片 MP4", AppleDownloadValidator.readInfo(fragFile).isFragmented());

        File textFile = write("notaudio.m4a", "{\"code\":401,\"msg\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8));
        assertThrows("错误 JSON 必须被拦下", () -> AppleDownloadValidator.validateFile(textFile, null, null));
    }

    /**
     * 下载前的计划校验
     */
    private static void testPlanValidation() {
        assertThrows("分片为空必须报错", () -> AppleDownloadValidator.validatePlan(plan("alac"), PlugBrType.APPLE_ALAC_2000));

        assertThrows("请求 alac 却拿到 aac 必须报错", () -> {
            AppleStreamUtils.StreamPlan p = plan("aac");
            p.getSegments().add(new AppleStreamUtils.Segment());
            AppleDownloadValidator.validatePlan(p, PlugBrType.APPLE_ALAC_2000);
        });

        assertThrows("keyIsKid 必须报错", () -> {
            AppleStreamUtils.StreamPlan p = plan("alac");
            p.getSegments().add(new AppleStreamUtils.Segment());
            p.setKeyIsKid(true);
            AppleDownloadValidator.validatePlan(p, PlugBrType.APPLE_ALAC_2000);
        });

        assertTrue("alac 对 alac 放行", planOk("alac", PlugBrType.APPLE_ALAC_2000));
        assertTrue("aac 请求放宽（不校验降级）", planOk("aac", PlugBrType.APPLE_AAC_256));
        assertTrue("atmos 流识别为 FairPlay", AppleDownloadValidator.isFairplay(fairplayPlan()));
        assertTrue("32 字节 contentKey 不算 FairPlay", !AppleDownloadValidator.isFairplay(cencPlan()));
    }

    /**
     * 目标容器策略：仅原始（不转码）时不动，其余按配置转 flac/mp3
     */
    private static void testExtensionPolicy() {
        assertTrue("仅原始（不转码）不转 alac", "m4a".equals(AppleTranscodeUtils.resolveExtension(
                AppleKeepMode.ORIGINAL, AppleTranscodeMode.AUTO, "alac")));
        assertTrue("both+auto+alac → flac", "flac".equals(AppleTranscodeUtils.resolveExtension(
                AppleKeepMode.BOTH, AppleTranscodeMode.AUTO, "alac")));
        assertTrue("both+auto+aac → mp3", "mp3".equals(AppleTranscodeUtils.resolveExtension(
                AppleKeepMode.BOTH, AppleTranscodeMode.AUTO, "aac")));
        assertTrue("both+auto+atmos → flac（5.1 装进 flac，不再回落 m4a）", "flac".equals(
                AppleTranscodeUtils.resolveExtension(AppleKeepMode.BOTH, AppleTranscodeMode.AUTO, "atmos")));
        assertTrue("both+auto+ac3 → flac", "flac".equals(
                AppleTranscodeUtils.resolveExtension(AppleKeepMode.BOTH, AppleTranscodeMode.AUTO, "ac3")));
        assertTrue("transcoded+mp3+alac → mp3", "mp3".equals(AppleTranscodeUtils.resolveExtension(
                AppleKeepMode.TRANSCODED, AppleTranscodeMode.MP3, "alac")));
        assertTrue("both+none → m4a", "m4a".equals(AppleTranscodeUtils.resolveExtension(
                AppleKeepMode.BOTH, AppleTranscodeMode.NONE, "alac")));
        assertTrue("both+flac+有损源 → flac（用户强选）", "flac".equals(AppleTranscodeUtils.resolveExtension(
                AppleKeepMode.BOTH, AppleTranscodeMode.FLAC, "aac")));

        //最终路径：同目录同主名，只换后缀
        File target = new File(workDir, "a/b/歌名 - 歌手.m4a");
        assertTrue("finalFile(.flac)", AppleTranscodeUtils.finalFile(target, "flac")
                .getName().equals("歌名 - 歌手.flac"));
        assertTrue("finalFile(m4a) 原样返回", AppleTranscodeUtils.finalFile(target, "m4a").equals(target));

        //sample entry → codec 反推（复用已有 m4a 时用）
        assertTrue("alac entry → alac", "alac".equals(AppleTranscodeUtils.codecOfSampleEntry("alac")));
        assertTrue("mp4a entry → aac", "aac".equals(AppleTranscodeUtils.codecOfSampleEntry("mp4a")));
        assertTrue("ec-3 entry → atmos", "atmos".equals(AppleTranscodeUtils.codecOfSampleEntry("ec-3")));
        assertTrue("空 entry → 空串", "".equals(AppleTranscodeUtils.codecOfSampleEntry(null)));
    }

    /**
     * 真实可解码的 alac 文件：生成 → 校验通过 / 时长不符被拦
     */
    private static void testRealAlacFile() throws Exception {
        File alac = generateAlac("real_alac.m4a", 10);
        AppleDownloadValidator.validateFile(alac, "alac", 10_000L);
        assertTrue("真实 alac 文件校验通过", true);
        assertThrows("时长差 50 秒必须报错", () -> AppleDownloadValidator.validateFile(alac, "alac", 60_000L));
        assertThrows("编码器写成 aac 必须报错", () -> AppleDownloadValidator.validateFile(alac, "aac", 10_000L));
    }

    /**
     * 重封装 + flac / mp3 转码
     */
    private static void testTranscode() throws Exception {
        File source = generateAlac("transcode_src.m4a", 8);

        File std = AppleTranscodeUtils.remuxToStandardM4a(source);
        assertTrue("重封装产出文件", std != null && std.isFile() && std.length() > 200_000);
        if (std != null) {
            AppleDownloadValidator.validateFile(std, "alac", 8_000L);
            assertTrue("重封装后仍是 alac", "alac".equals(AppleDownloadValidator.readInfo(std).getSampleEntry()));
            assertTrue("重封装后不再分片", !AppleDownloadValidator.readInfo(std).isFragmented());
        }

        File flac = new File(workDir, "out.flac");
        AppleTranscodeUtils.toFlac(std == null ? source : std, flac);
        assertTrue("flac 文件存在且非空", flac.isFile() && flac.length() > 100_000);
        assertTrue("flac 魔数是 fLaC", magic(flac, 4).equals("fLaC"));
        //flac 不是 MP4，按 box 解析必然失败——这正好说明校验器不会把 flac 当 m4a 放行
        assertThrows("flac 不能被当成 MP4 解析", () -> AppleDownloadValidator.readInfo(flac));

        File mp3 = new File(workDir, "out.mp3");
        AppleTranscodeUtils.toMp3(std == null ? source : std, mp3, 320);
        assertTrue("mp3 文件存在且非空", mp3.isFile() && mp3.length() > 50_000);
        byte[] head = readHead(mp3, 3);
        boolean id3 = head[0] == 'I' && head[1] == 'D' && head[2] == '3';
        boolean sync = (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
        assertTrue("mp3 头是 ID3 或帧同步", id3 || sync);
        //mp3 320k 8 秒约 320KB，浮动给到 200KB~600KB
        assertTrue("mp3 体积在合理区间（" + mp3.length() + "）", mp3.length() > 200_000 && mp3.length() < 700_000);

        assertTrue("mp3 码率归一 320", AppleTranscodeUtils.normalizeMp3BitRate(2000) == 320);
        assertTrue("HE-AAC 128 提升到 160", AppleTranscodeUtils.mp3BitRateFor("aac-he", 128) == 160);
        assertTrue("alac 转 mp3 用 320", AppleTranscodeUtils.mp3BitRateFor("alac", 2000) == 320);
    }

    /**
     * 复用已存在的 m4a：只换容器、不重下，源文件保留
     */
    private static void testConvertExisting() throws Exception {
        File source = generateAlac("reuse_src.m4a", 8);
        File dir = new File(workDir, "reuse");
        assertTrue("建目标目录", dir.isDirectory() || dir.mkdirs());
        File target = new File(dir, "复用 - 歌手.m4a");

        File flac = AppleTranscodeUtils.convertExisting(source, target, 2000, "alac",
                AppleKeepMode.TRANSCODED, AppleTranscodeMode.AUTO);
        assertTrue("已有 m4a → 本地转出 flac", flac != null && flac.isFile() && flac.getName().endsWith(".flac"));
        assertTrue("复用转码后源 m4a 保留", source.isFile());
        assertTrue("flac 魔数正确", flac != null && magic(flac, 4).equals("fLaC"));

        assertTrue("仅原始（不转码）不复用转码", AppleTranscodeUtils.convertExisting(source, target, 2000,
                "alac", AppleKeepMode.ORIGINAL, AppleTranscodeMode.AUTO) == null);
        assertTrue("配置成不转码时不复用", AppleTranscodeUtils.convertExisting(source, target, 2000,
                "alac", AppleKeepMode.TRANSCODED, AppleTranscodeMode.NONE) == null);
    }

    /**
     * 「仅转码」落盘时，历史遗留的同名 m4a 要一起清掉
     * <p>否则目录里会同时躺着 m4a 与新生成的 flac，用户看起来就是"配置改了但还是 m4a"。</p>
     */
    private static void testStoreStaleM4aCleanup() throws Exception {
        File source = generateAlac("stale_src.m4a", 8);
        File dir = new File(workDir, "stale");
        assertTrue("建目标目录", dir.isDirectory() || dir.mkdirs());
        File target = new File(dir, "旧配置 - 歌手.m4a");
        Files.copy(source.toPath(), target.toPath());

        File flac = AppleTranscodeUtils.store(source, target, 2000, "alac",
                AppleKeepMode.TRANSCODED, AppleTranscodeMode.AUTO);
        assertTrue("仅转码 → 产出 flac", flac.getName().endsWith(".flac") && flac.isFile());
        assertTrue("仅转码 → 历史遗留 m4a 已清掉", !target.exists());
        assertTrue("仅转码 → 解密中间产物已移走", !source.exists());
    }

    /**
     * 真实歌曲跑一遍"解密产物 → 落盘 → 按配置转码"的完整落盘编排
     * <p>这条覆盖的就是 handler 里 {@code AppleTranscodeUtils.store} 那一步：
     * 覆盖原始 / 原始+转码 / 仅转码三种保留方式。</p>
     */
    private static void testStoreOnRealSong() throws Exception {
        File real = new File("C:/Users/shang/Desktop/temp/full_alac.m4a");
        if (!real.isFile()) {
            log.info("跳过落盘编排用例：找不到 {}", real.getAbsolutePath());
            return;
        }

        //仅原始：直接移动成 m4a，不转码
        File src1 = copy(real, new File(workDir, "store_src1.m4a"));
        File target1 = new File(new File(workDir, "only_original"), "歌名 - 歌手.m4a");
        File out1 = AppleTranscodeUtils.store(src1, target1, 2000, "alac",
                AppleKeepMode.ORIGINAL, AppleTranscodeMode.AUTO);
        assertTrue("仅原始 → 落 m4a", out1.getName().endsWith(".m4a") && out1.isFile());
        assertTrue("仅原始 → 临时文件已移走", !src1.exists());

        //原始+转码：flac 与 m4a 都在
        File src2 = copy(real, new File(workDir, "store_src2.m4a"));
        File target2 = new File(new File(workDir, "both"), "歌名 - 歌手.m4a");
        File out2 = AppleTranscodeUtils.store(src2, target2, 2000, "alac",
                AppleKeepMode.BOTH, AppleTranscodeMode.AUTO);
        assertTrue("原始+转码 → 产出 flac", out2.getName().endsWith(".flac") && out2.isFile());
        assertTrue("原始+转码 → m4a 也保留", target2.isFile() && target2.length() > 30_000_000L);
        assertTrue("原始+转码 → flac 体积合理（" + out2.length() + "）",
                out2.length() > 28_000_000L && out2.length() < 45_000_000L);

        //仅转码：只留 flac
        File src3 = copy(real, new File(workDir, "store_src3.m4a"));
        File target3 = new File(new File(workDir, "only_transcoded"), "歌名 - 歌手.m4a");
        File out3 = AppleTranscodeUtils.store(src3, target3, 2000, "alac",
                AppleKeepMode.TRANSCODED, AppleTranscodeMode.AUTO);
        assertTrue("仅转码 → 产出 flac", out3.getName().endsWith(".flac") && out3.isFile());
        assertTrue("仅转码 → m4a 不保留", !target3.exists());

        //仅转码 + mp3
        File src4 = copy(real, new File(workDir, "store_src4.m4a"));
        File target4 = new File(new File(workDir, "only_mp3"), "歌名 - 歌手.m4a");
        File out4 = AppleTranscodeUtils.store(src4, target4, 2000, "alac",
                AppleKeepMode.TRANSCODED, AppleTranscodeMode.MP3);
        assertTrue("仅转码 mp3 → 产出 mp3", out4.getName().endsWith(".mp3") && out4.isFile());
        assertTrue("仅转码 mp3 → 体积合理（" + out4.length() + "）",
                out4.length() > 9_000_000L && out4.length() < 14_000_000L);
    }

    /**
     * 有本地真实解密产物时，用真实歌曲跑一遍重封装与转码（没有就跳过）
     * <p>单测里生成的白噪声只能证明"能转"，真实歌曲能证明"转出来还是 297.2 秒、体积合理"。</p>
     */
    private static void testRealSongIfPresent() throws Exception {
        File real = new File("C:/Users/shang/Desktop/temp/full_alac.m4a");
        if (!real.isFile()) {
            log.info("跳过真实歌曲用例：找不到 {}", real.getAbsolutePath());
            return;
        }
        //顺带验证下载日志在真实数据上的可读性：整段重封装 + 转码都会带同一个 [apple-dl#...] 标记
        try (AppleDownloadTrace trace = AppleDownloadTrace.start("536115195", "真实歌曲")) {
            try {
                runRealSong(real);
                AppleDownloadTrace.summary(true);
            } catch (Throwable e) {
                AppleDownloadTrace.summary(false);
                throw e;
            }
        }
    }

    /**
     * 真实歌曲的重封装 + 校验 + 转码（由 {@link #testRealSongIfPresent()} 在跟踪器内调用）
     *
     * @param real 本机真实解密产物
     */
    private static void runRealSong(File real) throws Exception {
        AppleDownloadTrace.stage("读取真实歌曲信息");
        AppleDownloadValidator.Info before = AppleDownloadValidator.readInfo(real);
        assertTrue("真实歌曲是分片 MP4", before.isFragmented());
        //分片 MP4 的 mdhd 时长常为 0（样本表在 moof 里），所以这里允许 0；
        //真正靠时长抓"分片没下全"是在重封装之后，那时 moov 里的时长是完整的
        assertTrue("真实歌曲分片态时长可读（" + before.getDurationMs() + "ms）",
                before.getDurationMs() == 0 || Math.abs(before.getDurationMs() - 297_200L) < 3_000L);

        AppleDownloadTrace.stage("重封装为标准 m4a");
        File std = AppleTranscodeUtils.remuxToStandardM4a(real);
        try {
            assertTrue("真实歌曲重封装成功", std != null && std.isFile());
            if (std != null) {
                AppleDownloadValidator.validateFile(std, "alac", 297_200L);
                AppleDownloadValidator.Info after = AppleDownloadValidator.readInfo(std);
                assertTrue("重封装后不再分片", !after.isFragmented());
                assertTrue("重封装后仍是 alac", "alac".equals(after.getSampleEntry()));
                assertTrue("重封装后时长不变（" + after.getDurationMs() + "ms）",
                        Math.abs(after.getDurationMs() - 297_200L) < 1_000L);

                File flac = new File(workDir, "real.flac");
                AppleDownloadTrace.stage("转码 FLAC 与 MP3");
                AppleTranscodeUtils.toFlac(std, flac);
                //36MB 的 alac 转 flac 体积应在 ±20% 内
                assertTrue("真实歌曲 flac 体积合理（" + flac.length() + "）",
                        flac.length() > 28_000_000L && flac.length() < 45_000_000L);

                File mp3 = new File(workDir, "real.mp3");
                AppleTranscodeUtils.toMp3(std, mp3, 320);
                //297.2s × 320kbps ÷ 8 ≈ 11.9MB
                assertTrue("真实歌曲 mp3 体积合理（" + mp3.length() + "）",
                        mp3.length() > 9_000_000L && mp3.length() < 14_000_000L);
            }
        } finally {
            if (std != null) {
                //noinspection ResultOfMethodCallIgnored
                std.delete();
            }
        }
    }

    // ================================================================ 造数据

    /**
     * 用内置 ffmpeg 生成一段白噪声 alac（白噪声压不动，文件够大，能过体积校验）
     */
    private static File generateAlac(String name, int seconds) throws Exception {
        String ffmpeg = AppleStreamUtils.ffmpegPath();
        if (ffmpeg == null) {
            throw new IllegalStateException("找不到 JavaCV 内置 ffmpeg，无法生成测试音频");
        }
        File out = new File(workDir, name);
        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-hide_banner");
        command.add("-loglevel");
        command.add("error");
        command.add("-y");
        command.add("-f");
        command.add("lavfi");
        command.add("-i");
        command.add("anoisesrc=d=" + seconds + ":c=pink:r=44100:a=0.2");
        command.add("-ac");
        command.add("2");
        command.add("-c:a");
        command.add("alac");
        command.add(out.getAbsolutePath());
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw new IllegalStateException("生成测试音频失败：" + text);
        }
        if (!out.isFile() || out.length() == 0) {
            throw new IllegalStateException("生成测试音频失败：没有产出文件");
        }
        log.info("生成测试音频 {}：{} 字节", name, out.length());
        return out;
    }

    /**
     * 构造一个最小可解析的 MP4：ftyp + moov(mvhd + trak(mdia(mdhd + minf(stbl(stsd))))) + mdat 填充
     */
    private static byte[] buildMp4(String sampleEntry, long timescale, long duration) {
        byte[] ftyp = box("ftyp", concat("isom".getBytes(StandardCharsets.ISO_8859_1), new byte[]{0, 0, 0, 1},
                "isomiso5".getBytes(StandardCharsets.ISO_8859_1)));

        byte[] mvhdV0 = new byte[4 + 4 + 4 + 4 + 4 + 4 + 2 + 2 + 8 + 36];
        mvhdV0[0] = 0;
        putU32(mvhdV0, 4, 0);
        putU32(mvhdV0, 8, 0);
        putU32(mvhdV0, 12, timescale);
        putU32(mvhdV0, 16, duration);
        byte[] mvhd = box("mvhd", mvhdV0);

        byte[] mdhdV0 = new byte[4 + 4 + 4 + 4 + 4 + 2 + 2];
        putU32(mdhdV0, 12, timescale);
        putU32(mdhdV0, 16, duration);
        byte[] mdhd = box("mdhd", mdhdV0);

        byte[] entry = new byte[8 + 8];
        putU32(entry, 0, entry.length);
        System.arraycopy(sampleEntry.getBytes(StandardCharsets.ISO_8859_1), 0, entry, 4, 4);
        byte[] stsdPayload = new byte[8];
        putU32(stsdPayload, 4, 1);
        byte[] stsd = box("stsd", concat(stsdPayload, entry));

        byte[] stbl = box("stbl", stsd);
        byte[] minf = box("minf", stbl);
        byte[] mdia = box("mdia", concat(mdhd, minf));
        byte[] trak = box("trak", mdia);
        byte[] moov = box("moov", concat(mvhd, trak));

        //填充到 200KB 以上，绕开体积下限（真实文件只会更大）
        byte[] mdat = box("mdat", new byte[300_000]);
        return concat(ftyp, moov, mdat);
    }

    /**
     * 只填了分片信息的计划（用于校验分片为空要报错）
     */
    private static AppleStreamUtils.StreamPlan plan(String codec) {
        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        plan.setAdamId("536115195");
        plan.setCodec(codec);
        plan.setPlaylistUrl("https://example.invalid/test.m3u8");
        return plan;
    }

    private static boolean planOk(String codec, PlugBrType br) {
        AppleStreamUtils.StreamPlan plan = plan(codec);
        plan.getSegments().add(new AppleStreamUtils.Segment());
        plan.setPlaylistSource("/m3u8");
        try {
            AppleDownloadValidator.validatePlan(plan, br);
            return true;
        } catch (IOException e) {
            log.warn("预期通过但失败：{} - {}", codec, e.getMessage());
            return false;
        }
    }

    private static AppleStreamUtils.StreamPlan fairplayPlan() {
        AppleStreamUtils.StreamPlan plan = plan("alac");
        plan.setContentKey("A".repeat(600));
        AppleStreamUtils.EncryptionInfo info = new AppleStreamUtils.EncryptionInfo();
        info.setScheme("cbcs");
        plan.setEncryption(info);
        return plan;
    }

    private static AppleStreamUtils.StreamPlan cencPlan() {
        AppleStreamUtils.StreamPlan plan = plan("aac");
        plan.setContentKey("AAAAAAAAAAAAAAAAAAAAAA==");
        AppleStreamUtils.EncryptionInfo info = new AppleStreamUtils.EncryptionInfo();
        info.setScheme("cenc");
        plan.setEncryption(info);
        return plan;
    }

    // ================================================================ 工具

    private static byte[] box(String type, byte[] payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int size = 8 + payload.length;
        out.write((size >>> 24) & 0xFF);
        out.write((size >>> 16) & 0xFF);
        out.write((size >>> 8) & 0xFF);
        out.write(size & 0xFF);
        byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
        out.write(t, 0, 4);
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            if (part != null) {
                out.write(part, 0, part.length);
            }
        }
        return out.toByteArray();
    }

    private static void putU32(byte[] b, int off, long value) {
        b[off] = (byte) ((value >>> 24) & 0xFF);
        b[off + 1] = (byte) ((value >>> 16) & 0xFF);
        b[off + 2] = (byte) ((value >>> 8) & 0xFF);
        b[off + 3] = (byte) (value & 0xFF);
    }

    private static File write(String name, byte[] data) throws IOException {
        File file = new File(workDir, name);
        try (OutputStream out = Files.newOutputStream(file.toPath())) {
            out.write(data);
        }
        return file;
    }

    /**
     * 复制文件（store 会移动文件，所以每个用例先复制一份）
     */
    private static File copy(File source, File target) throws IOException {
        if (target.getParentFile() != null) {
            target.getParentFile().mkdirs();
        }
        Files.copy(source.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    private static String magic(File file, int len) throws IOException {
        byte[] head = readHead(file, len);
        return new String(head, StandardCharsets.ISO_8859_1);
    }

    private static byte[] readHead(File file, int len) throws IOException {
        byte[] head = new byte[len];
        try (java.io.InputStream in = Files.newInputStream(file.toPath())) {
            int read = in.readNBytes(head, 0, len);
            if (read < len) {
                throw new IOException("文件太短：" + file.getName());
            }
        }
        return head;
    }

    private static void deleteDir(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    deleteDir(f);
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        dir.delete();
    }

    private static void assertTrue(String name, boolean condition) {
        if (condition) {
            passCount++;
            log.info("✓ {}", name);
        } else {
            failCount++;
            log.error("✗ {}", name);
        }
    }

    private static void assertThrows(String name, ThrowingRunnable runnable) {
        try {
            runnable.run();
            failCount++;
            log.error("✗ {}（没有抛异常）", name);
        } catch (Exception e) {
            passCount++;
            log.info("✓ {} → {}", name, e.getMessage());
        }
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
