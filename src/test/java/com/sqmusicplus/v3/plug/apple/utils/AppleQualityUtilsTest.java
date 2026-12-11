package com.sqmusicplus.v3.plug.apple.utils;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.sqmusicplus.v3.base.enums.PlugBrType;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * @Classname AppleQualityUtilsTest
 * @Description apple 音质档位解析自测（不联网）
 * <p>覆盖两件事：Apple 官方 audioVariants 的档位映射、拿不到 audioVariants 时 m3u8 兜底解析。</p>
 * <p>运行方式：直接执行 main 方法（本项目接口类测试统一 main 风格）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/6
 * @Created by SQ
 */
@Slf4j
public class AppleQualityUtilsTest {

    /**
     * 兜底路径用的主清单：一档 alac（高带宽）、一档 atmos、一档 aac、一档 HE、一档 legacy
     * <p>atmos 的 CODECS 写的是 ec-3，解析结果里不该多出一条 AC3 5.1。</p>
     */
    private static final String MASTER = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,AUDIO="alac",CODECS="alac"
            a.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=768000,AUDIO="atmos",CODECS="ec-3"
            b.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=256000,AUDIO="aac",CODECS="mp4a.40.2"
            c.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=64000,AUDIO="aud-aache",CODECS="mp4a.40.5"
            d.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=128000,AUDIO="aac-legacy",CODECS="mp4a.40.2"
            e.m3u8
            """;

    private static int passCount = 0;

    private static int failCount = 0;

    public static void main(String[] args) {
        testAudioVariants();
        testAudioTraits();
        testM3u8Fallback();
        testInitParams();
        log.info("\n======================================================");
        log.info("  AppleQualityUtilsTest 结束：通过 {} 项，失败 {} 项", passCount, failCount);
        log.info("======================================================");
    }

    /**
     * Apple 官方 audioVariants → 档位，一个档位一个类型
     */
    private static void testAudioVariants() {
        log.info("\n########## audioVariants 映射 ##########");
        List<PlugBrType> lossless = from("[\"lossless\",\"lossy-stereo\"]");
        log.info("  lossless -> {}", lossless);
        check("lossless 有无损档", lossless.contains(PlugBrType.APPLE_ALAC_2000));
        check("lossless 不是高解析", !lossless.contains(PlugBrType.APPLE_ALAC_HIRES_6000));
        check("lossy-stereo 展开 256/128/HE64", lossless.contains(PlugBrType.APPLE_AAC_256)
                && lossless.contains(PlugBrType.APPLE_AAC_128) && lossless.contains(PlugBrType.APPLE_AAC_HE_64));

        List<PlugBrType> hires = from("[\"hi-res-lossless\",\"lossless\",\"lossy-stereo\"]");
        log.info("  hi-res-lossless + lossless -> {}", hires);
        check("高解析档在列表里", hires.contains(PlugBrType.APPLE_ALAC_HIRES_6000));
        check("无损档同时在列表里（不能只报最高档）", hires.contains(PlugBrType.APPLE_ALAC_2000));
        check("高解析的歌也有 AAC 三档", hires.contains(PlugBrType.APPLE_AAC_256)
                && hires.contains(PlugBrType.APPLE_AAC_128) && hires.contains(PlugBrType.APPLE_AAC_HE_64));

        List<PlugBrType> atmos = from("[\"dolby-atmos\",\"lossy-stereo\"]");
        log.info("  dolby-atmos -> {}", atmos);
        check("atmos 有全景声档", atmos.contains(PlugBrType.APPLE_ATMOS_768));
        check("atmos 不会多出 AC3 5.1", !atmos.contains(PlugBrType.APPLE_AC3_640));

        List<PlugBrType> dolby = from("[\"dolby-audio\",\"lossy-stereo\"]");
        log.info("  dolby-audio -> {}", dolby);
        check("dolby-audio 映射成 AC3 5.1", dolby.contains(PlugBrType.APPLE_AC3_640));

        check("空数组返回空", from("[]").isEmpty());
        check("null 返回空", AppleQualityUtils.fromAudioVariants(null).isEmpty());
        check("只认空间音频标记时不报档位", from("[\"spatial\"]").isEmpty());
        check("档位按码率升序", from("[\"lossless\",\"dolby-atmos\",\"lossy-stereo\"]").stream()
                .map(PlugBrType::getBit).toList().stream().sorted().toList()
                .equals(from("[\"lossless\",\"dolby-atmos\",\"lossy-stereo\"]").stream()
                        .map(PlugBrType::getBit).toList()));
    }

    /**
     * audioTraits 兜底：只有「标记」没有流清单，AAC 三档要按「都有」补齐
     */
    private static void testAudioTraits() {
        log.info("\n########## audioTraits 兜底 ##########");
        List<PlugBrType> lossless = traitsOf("[\"lossless\",\"apple-digital-master\"]");
        log.info("  [lossless] -> {}", lossless);
        check("traits lossless 有无损档", lossless.contains(PlugBrType.APPLE_ALAC_2000));
        check("traits lossless 补齐 AAC 三档", lossless.size() == 4
                && lossless.contains(PlugBrType.APPLE_AAC_256)
                && lossless.contains(PlugBrType.APPLE_AAC_128)
                && lossless.contains(PlugBrType.APPLE_AAC_HE_64));

        List<PlugBrType> hires = traitsOf("[\"hi-res-lossless\",\"lossless\"]");
        log.info("  [hi-res-lossless, lossless] -> {}", hires);
        check("traits 高解析同时报无损", hires.contains(PlugBrType.APPLE_ALAC_HIRES_6000)
                && hires.contains(PlugBrType.APPLE_ALAC_2000));

        List<PlugBrType> atmos = traitsOf("[\"dolby-atmos\",\"lossless\"]");
        log.info("  [dolby-atmos, lossless] -> {}", atmos);
        check("traits 全景声在列表里", atmos.contains(PlugBrType.APPLE_ATMOS_768));

        check("只有 spatial 不报档位", traitsOf("[\"spatial\"]").isEmpty());
        check("空 traits 返回空", AppleQualityUtils.fromAudioTraits(null).isEmpty());
    }

    /**
     * 拿不到 audioVariants 时按 m3u8 兜底，档位要准、不能凭空多出 AC3
     */
    private static void testM3u8Fallback() {
        log.info("\n########## m3u8 兜底解析 ##########");
        List<PlugBrType> bits = AppleQualityUtils.parseBits(MASTER);
        log.info("  解析结果 -> {}", bits);
        check("识别出 5 档", bits.size() == 5);
        check("带宽 6Mbps 的 alac 记成高解析", bits.contains(PlugBrType.APPLE_ALAC_HIRES_6000));
        check("atmos 档正确", bits.contains(PlugBrType.APPLE_ATMOS_768));
        check("aac 档是 256", bits.contains(PlugBrType.APPLE_AAC_256));
        check("组名 aud-aache 靠 CODECS 识别成 HE", bits.contains(PlugBrType.APPLE_AAC_HE_64));
        check("aac-legacy 是 128 档", bits.contains(PlugBrType.APPLE_AAC_128));
        check("atmos 的 ec-3 没被算成 AC3 5.1", !bits.contains(PlugBrType.APPLE_AC3_640));
        check("空清单返回空", AppleQualityUtils.parseBits("").isEmpty());
    }

    /**
     * init 段的真实参数解析：alac magic cookie 的位深/采样率、AAC 的 AudioSpecificConfig
     * <p>不联网：直接用构造出来的 mp4 盒子喂 {@code fillFromInit}。</p>
     */
    private static void testInitParams() {
        log.info("\n########## init 段参数解析 ##########");

        AppleQualityUtils.QualityProbe hires = probeOf(alacInit(24, 96000, 2));
        log.info("  alac 24bit/96kHz -> codec={}, {}bit/{}Hz, {}声道, 档位={}",
                hires.getCodec(), hires.getBitDepth(), hires.getSampleRate(),
                hires.getChannels(), hires.getQualityId());
        check("alac 位深 24", Integer.valueOf(24).equals(hires.getBitDepth()));
        check("alac 采样率 96kHz", Integer.valueOf(96000).equals(hires.getSampleRate()));
        check("alac 声道 2", Integer.valueOf(2).equals(hires.getChannels()));
        check("alac 24/96 记成高解析无损", "apple_alac_hires_6000".equals(hires.getQualityId()));

        AppleQualityUtils.QualityProbe lossless = probeOf(alacInit(16, 44100, 2));
        log.info("  alac 16bit/44.1kHz -> 档位={}", lossless.getQualityId());
        check("alac 16/44.1 记成普通无损", "apple_alac_2000".equals(lossless.getQualityId()));

        AppleQualityUtils.QualityProbe aac = probeOf(aacInit(0x11, 0x90));
        log.info("  aac LC 48kHz -> codec={}, {}Hz, {}声道, 档位={}",
                aac.getCodec(), aac.getSampleRate(), aac.getChannels(), aac.getQualityId());
        check("aac LC 采样率 48kHz", Integer.valueOf(48000).equals(aac.getSampleRate()));
        check("aac LC 声道 2", Integer.valueOf(2).equals(aac.getChannels()));
        check("aac LC 记成 256 档", "apple_aac_256".equals(aac.getQualityId()));

        AppleQualityUtils.QualityProbe he = probeOf(aacInit(0x2B, 0x10));
        log.info("  HE-AAC 核 24kHz -> codec={}, 输出 {}Hz, sbr={}, 档位={}",
                he.getCodec(), he.getSampleRate(), he.isSbr(), he.getQualityId());
        check("HE-AAC 采样率翻倍成 48kHz", Integer.valueOf(48000).equals(he.getSampleRate()));
        check("HE-AAC 核心采样率 24kHz", Integer.valueOf(24000).equals(he.getBaseSampleRate()));
        check("HE-AAC 记成 HE64 档", "apple_aac_he_64".equals(he.getQualityId()));

        //拿不到 init 时不能瞎报：编码器都认不出就该是 null
        AppleQualityUtils.QualityProbe unknown = new AppleQualityUtils.QualityProbe();
        AppleQualityUtils.resolveBit(unknown);
        check("没有编码器时不报档位", unknown.getQualityId() == null);
    }

    /**
     * 构造一个带 alac magic cookie 的 init（moov > alac）
     */
    private static byte[] alacInit(int bitDepth, int sampleRate, int channels) {
        byte[] body = new byte[28];
        putU32(body, 4, 4096);          //frameLength
        body[8] = 0;                    //compatibleVersion
        body[9] = (byte) bitDepth;
        body[10] = 40;                  //pb
        body[11] = 10;                  //mb
        body[12] = 14;                  //kb
        body[13] = (byte) channels;
        putU16(body, 14, 255);          //maxRun
        putU32(body, 16, 0);            //maxFrameBytes
        putU32(body, 20, 0);            //avgBitRate
        putU32(body, 24, sampleRate);
        return box("moov", box("alac", body));
    }

    /**
     * 构造一个带 esds（DecoderSpecificInfo）的 init（moov > esds）
     */
    private static byte[] aacInit(int asc0, int asc1) {
        byte[] body = new byte[4 + 4 + 2];
        body[4] = 0x05;                 //DecoderSpecificInfo 标签
        body[5] = 0x02;                 //长度 2
        body[6] = (byte) asc0;
        body[7] = (byte) asc1;
        return box("moov", box("esds", body));
    }

    private static AppleQualityUtils.QualityProbe probeOf(byte[] init) {
        AppleQualityUtils.QualityProbe probe = new AppleQualityUtils.QualityProbe();
        AppleQualityUtils.fillFromInit(probe, init);
        AppleQualityUtils.resolveBit(probe);
        return probe;
    }

    /**
     * 拼一个 mp4 盒子：4 字节长度 + 4 字节类型 + 内容
     */
    private static byte[] box(String type, byte[]... children) {
        byte[] content = children.length == 0 ? new byte[0] : concat(children);
        byte[] out = new byte[8 + content.length];
        putU32(out, 0, out.length);
        byte[] typeBytes = type.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(typeBytes, 0, out, 4, 4);
        System.arraycopy(content, 0, out, 8, content.length);
        return out;
    }

    private static byte[] concat(byte[]... arrays) {
        int length = 0;
        for (byte[] array : arrays) {
            length += array.length;
        }
        byte[] out = new byte[length];
        int p = 0;
        for (byte[] array : arrays) {
            System.arraycopy(array, 0, out, p, array.length);
            p += array.length;
        }
        return out;
    }

    private static void putU32(byte[] data, int p, int value) {
        data[p] = (byte) (value >>> 24);
        data[p + 1] = (byte) (value >>> 16);
        data[p + 2] = (byte) (value >>> 8);
        data[p + 3] = (byte) value;
    }

    private static void putU16(byte[] data, int p, int value) {
        data[p] = (byte) (value >>> 8);
        data[p + 1] = (byte) value;
    }

    private static List<PlugBrType> from(String json) {
        JSONArray array = JSON.parseArray(json);
        return AppleQualityUtils.fromAudioVariants(array);
    }

    private static List<PlugBrType> traitsOf(String json) {
        JSONArray array = JSON.parseArray(json);
        return AppleQualityUtils.fromAudioTraits(array);
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passCount++;
            log.info("  ✅ {}", name);
        } else {
            failCount++;
            log.info("  ❌ {}", name);
        }
    }
}
