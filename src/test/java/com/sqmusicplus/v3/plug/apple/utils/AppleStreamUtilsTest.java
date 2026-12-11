package com.sqmusicplus.v3.plug.apple.utils;

import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * @Classname AppleStreamUtilsTest
 * @Description Apple 音频流解析单测（不联网：直接喂样例 m3u8 文本）
 * <p>覆盖三件事：主清单选音质、媒体清单解析 init/密钥/分片、contentKey 转 hex。</p>
 * <p>运行方式：直接执行 main 方法（本项目接口类测试统一 main 风格）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/3
 * @Created by SQ
 */
@Slf4j
public class AppleStreamUtilsTest {

    /**
     * 主清单：alac / aac / aac-he 三档，音频流清单在 EXT-X-MEDIA 的 URI 上
     */
    private static final String MASTER = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud-alac",NAME="alac",DEFAULT=NO,AUTOSELECT=YES,URI="alac/index.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud-aache",NAME="aac-he",DEFAULT=NO,AUTOSELECT=YES,URI="aache/index.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud-aac",NAME="aac",DEFAULT=YES,AUTOSELECT=YES,URI="aac/index.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,AUDIO="aud-alac",CODECS="alac"
            alac/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=128000,AUDIO="aud-aache",CODECS="mp4a.40.5"
            aache/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=320000,AUDIO="aud-aac",CODECS="mp4a.40.2"
            aac/index.m3u8
            """;

    /**
     * 媒体清单：init 段 + skd:// 密钥 + 三个分片（第三个沿用上一个 BYTERANGE 的结束位置）
     */
    private static final String MEDIA = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:10
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="800@0"
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://itunes.apple.com/sample-key",KEYFORMAT="com.apple.streamingkeydelivery",KEYFORMATVERSIONS="1"
            #EXTINF:9.9,
            #EXT-X-BYTERANGE:1500@0
            seg1.m4s
            #EXTINF:9.9,
            #EXT-X-BYTERANGE:1500@1500
            seg1.m4s
            #EXTINF:9.9,
            #EXT-X-BYTERANGE:999
            seg1.m4s
            #EXT-X-ENDLIST
            """;

    private static final String MEDIA_BASE = "https://audio-ssl.itunes.apple.com/alac/index.m3u8";

    /**
     * Apple enhancedHls 的真实结构：第一个分片用共享 prefetch 密钥，之后切换成每曲密钥
     * （取自 536115195 的 P1235934436_..._alac.m3u8，去掉了多余分片）
     */
    private static final String MEDIA_MULTI_KEY = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:15
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://itunes.apple.com/P000000000/s1/e1",KEYFORMAT="com.apple.streamingkeydelivery",KEYFORMATVERSIONS="1"
            #EXT-X-MAP:URI="P1235934436_A536115195_audio_en_gr1411_alac_m.mp4",BYTERANGE="1020@0"
            #EXTINF:14.95365,
            #EXT-X-BYTERANGE:1389838@1020
            P1235934436_A536115195_audio_en_gr1411_alac_m.mp4
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://itunes.apple.com/p1235934436/c6",KEYFORMAT="com.apple.streamingkeydelivery",KEYFORMATVERSIONS="1"
            #EXTINF:14.95365,
            #EXT-X-BYTERANGE:1873702@1390858
            P1235934436_A536115195_audio_en_gr1411_alac_m.mp4
            #EXTINF:14.95365,
            #EXT-X-BYTERANGE:1736868@3264560
            P1235934436_A536115195_audio_en_gr1411_alac_m.mp4
            #EXT-X-ENDLIST
            """;

    /**
     * 主清单：两条 alac（无损 1Mbps / 高解析 6Mbps），用来验证无损两档能按带宽分开
     */
    private static final String MASTER_TWO_ALAC = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud-alac",NAME="lossless",URI="alac/index.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud-hires",NAME="hi-res",URI="hires/index.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000000,AUDIO="aud-alac",CODECS="alac"
            alac/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,AUDIO="aud-hires",CODECS="alac"
            hires/index.m3u8
            """;

    private static int passCount = 0;

    private static int failCount = 0;

    public static void main(String[] args) {
        testChooseQuality();
        testAlacTierByBandwidth();
        testAlacInfoFromInit();
        testCodecFromInit();
        testParseMedia();
        testHexKey();
        testPlainStream();
        testPlaylistUrlDetect();
        testInlineKey();
        testPrefetchKey();
        testMultiKey();
        testEncryptionHeader();
        testTencCbcs();
        log.info("\n======================================================");
        log.info("  AppleStreamUtilsTest 结束：通过 {} 项，失败 {} 项", passCount, failCount);
        log.info("======================================================");
    }

    /**
     * wrapper /m3u8 的 m3u8 字段是清单 URL 还是清单文本：URL 要拉一次文本，文本直接解析
     */
    private static void testPlaylistUrlDetect() {
        log.info("\n########## 清单地址识别 ##########");
        check("带签名的 m3u8 URL 识别为 URL", AppleStreamUtils.isPlaylistUrl(
                "https://play.itunes.apple.com/WebObjects/MZPlay.woa/hls/playlist/536115195.m3u8?sig=abc&ts=1"));
        check("无签名参数的 m3u8 URL 识别为 URL",
                AppleStreamUtils.isPlaylistUrl("https://audio-ssl.itunes.apple.com/x/index.m3u8"));
        check("清单文本（#EXTM3U 开头）不是 URL", !AppleStreamUtils.isPlaylistUrl("#EXTM3U\n#EXT-X-VERSION:7"));
        check("相对分片名不是 URL", !AppleStreamUtils.isPlaylistUrl("mzaf_A536115195.rmhq.aac.wa.mp4"));
        check("空串不是 URL", !AppleStreamUtils.isPlaylistUrl(" "));
        check("http 开头但不是 m3u8 结尾不算", !AppleStreamUtils.isPlaylistUrl("https://example.com/index.json"));
        //真实案例：/plan 曾把这行当成“唯一分片”，导致 segmentCount=1、init/密钥全空
        check("/webplayback 返回的媒体清单地址识别为 URL", AppleStreamUtils.isPlaylistUrl(
                "https://aod-ssl.itunes.apple.com/itunes-assets/Music211/v4/ca/48/e7/"
                        + "ca48e77d-1399-58b3-efdf-854d2d2bfad8/mzaf_A536115195.rphq.aac.wa.m3u8"));
        check("多行清单文本（含换行）一律不是 URL", !AppleStreamUtils.isPlaylistUrl(
                "#EXTM3U\nhttps://aod-ssl.itunes.apple.com/x/mzaf_A536115195.rphq.aac.wa.m3u8"));
    }

    /**
     * 主清单选音质：alac / aac / aac-he 三种都要命中自己那条，不能用 "aac" 误命中 "aac-he"
     */
    private static void testChooseQuality() {
        log.info("\n########## 主清单选音质 ##########");
        for (String quality : List.of("alac", "aac", "aac-he")) {
            AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
            AppleStreamUtils.parseMaster(plan, MASTER);
            AppleStreamUtils.Variant chosen = AppleStreamUtils.chooseVariant(plan, quality);
            String codec = AppleStreamUtils.codecOf(chosen);
            String playlist = AppleStreamUtils.playlistUrlOf(plan, chosen);
            log.info("  {} -> AUDIO={}，codec={}，audioGroup 清单={}", quality, chosen.getAudio(), codec, playlist);
            String expected = switch (quality) {
                case "alac" -> "alac/";
                case "aac-he" -> "aache/";
                default -> "aac/";
            };
            check("变体数量=3", plan.getVariants().size() == 3);
            check("音频组数量=3", plan.getAudioGroups().size() == 3);
            check("命中 " + quality + " 对应的音频流", playlist.startsWith(expected));
            check("CODECS 能匹配到目标音质", AppleStreamUtils.score(chosen.getCodecs(), quality) > 0);
        }
        //没指定音质时回落第一条
        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMaster(plan, MASTER);
        AppleStreamUtils.Variant first = AppleStreamUtils.chooseVariant(plan, null);
        log.info("  未指定音质 -> {}（应带一条 note）", first.getAudio());
        check("未指定音质时用第一条", "aud-alac".equals(first.getAudio()));
        check("未指定音质有提示", !plan.getNotes().isEmpty());
        //目标不存在时回落第一条并提示
        AppleStreamUtils.StreamPlan missing = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMaster(missing, MASTER);
        AppleStreamUtils.Variant fallback = AppleStreamUtils.chooseVariant(missing, "atmos");
        log.info("  请求 atmos（清单里没有）-> 回落 {}", fallback.getAudio());
        check("目标缺失时回落", "aud-alac".equals(fallback.getAudio()));
        check("目标缺失有提示", !missing.getNotes().isEmpty());
    }

    /**
     * alac 两档在清单里同名，选变体时按 BANDWIDTH 区分：要高解析选带宽大的，要无损选小的
     */
    private static void testAlacTierByBandwidth() {
        log.info("\n########## 无损 / 高解析选变体 ##########");
        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMaster(plan, MASTER_TWO_ALAC);
        check("两条 alac 变体", plan.getVariants().size() == 2);

        AppleStreamUtils.Variant hires = AppleStreamUtils.chooseVariant(plan, "alac-hires");
        log.info("  alac-hires -> AUDIO={}，bandwidth={}", hires.getAudio(), hires.getBandwidth());
        check("请求高解析命中 6Mbps 那条", hires.getBandwidth() == 6_000_000L);
        check("高解析的编码器仍是 alac", "alac".equals(AppleStreamUtils.codecOf(hires)));

        AppleStreamUtils.StreamPlan plan2 = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMaster(plan2, MASTER_TWO_ALAC);
        AppleStreamUtils.Variant lossless = AppleStreamUtils.chooseVariant(plan2, "alac");
        log.info("  alac -> AUDIO={}，bandwidth={}", lossless.getAudio(), lossless.getBandwidth());
        check("请求无损命中 1Mbps 那条", lossless.getBandwidth() == 1_000_000L);

        //高解析的清单里没有高解析那条时，仍要能选到 alac
        AppleStreamUtils.StreamPlan only = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMaster(only, MASTER);
        check("清单只有一条 alac 时，要高解析也能选到",
                "alac".equals(AppleStreamUtils.codecOf(AppleStreamUtils.chooseVariant(only, "alac-hires"))));
    }

    /**
     * init 里的 alac magic cookie 决定实际档位：>48kHz 记高解析
     */
    private static void testAlacInfoFromInit() {
        log.info("\n########## init 的 alac 参数 ##########");
        AppleStreamUtils.StreamPlan hires = new AppleStreamUtils.StreamPlan();
        hires.setCodec("alac");
        AppleStreamUtils.fillAlacInfo(hires, alacInit(24, 96000));
        log.info("  24bit/96000Hz -> codec={}，notes={}", hires.getCodec(), hires.getNotes());
        check("24/96 升级成 alac-hires", "alac-hires".equals(hires.getCodec()));
        check("解析出位深 24", Integer.valueOf(24).equals(hires.getAlacBitDepth()));
        check("解析出采样率 96000", Integer.valueOf(96000).equals(hires.getAlacSampleRate()));

        AppleStreamUtils.StreamPlan cd = new AppleStreamUtils.StreamPlan();
        cd.setCodec("alac");
        AppleStreamUtils.fillAlacInfo(cd, alacInit(16, 44100));
        log.info("  16bit/44100Hz -> codec={}", cd.getCodec());
        check("16/44.1 保持无损", "alac".equals(cd.getCodec()));
        check("16/44.1 采样率正确", Integer.valueOf(44100).equals(cd.getAlacSampleRate()));

        AppleStreamUtils.StreamPlan none = new AppleStreamUtils.StreamPlan();
        none.setCodec("aac");
        AppleStreamUtils.fillAlacInfo(none, new byte[]{0, 0, 0, 8, 'f', 't', 'y', 'p'});
        check("没有 alac 盒时不动 codec", "aac".equals(none.getCodec()));
        check("没有 alac 盒时没有采样率", none.getAlacSampleRate() == null);
    }

    /**
     * 造一个只含 alac magic cookie 的 init 段
     */
    private static byte[] alacInit(int bitDepth, int sampleRate) {
        byte[] payload = new byte[28];
        payload[9] = (byte) bitDepth;
        payload[24] = (byte) (sampleRate >>> 24);
        payload[25] = (byte) (sampleRate >>> 16);
        payload[26] = (byte) (sampleRate >>> 8);
        payload[27] = (byte) sampleRate;
        return box("alac", payload);
    }

    /**
     * 单媒体清单（无 STREAM-INF/CODECS）时从 init 补编码器：aac / aac-he / atmos / enca
     * <p>对应真实故障：rphq.aac 这类 AAC 流 codec 一直为空，被 validatePlan 拒掉。</p>
     */
    private static void testCodecFromInit() {
        log.info("\n########## 单媒体清单从 init 补编码器 ##########");

        //AAC-LC：esds 里的 AudioSpecificConfig aot=2
        AppleStreamUtils.StreamPlan aac = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.fillCodecFromInit(aac, aacInit(2));
        log.info("  AAC-LC init -> codec={}", aac.getCodec());
        check("AAC-LC 补出 aac", "aac".equals(aac.getCodec()));
        check("补编码器有 note", aac.getNotes().stream().anyMatch(n -> n.contains("从 init 补出编码器")));

        //HE-AAC：aot=5（SBR）
        AppleStreamUtils.StreamPlan he = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.fillCodecFromInit(he, aacInit(5));
        log.info("  HE-AAC init -> codec={}", he.getCodec());
        check("HE-AAC 补出 aac-he", "aac-he".equals(he.getCodec()));

        //Atmos：dec3 盒
        AppleStreamUtils.StreamPlan atmos = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.fillCodecFromInit(atmos, atmosInit());
        check("dec3 补出 atmos", "atmos".equals(atmos.getCodec()));

        //加密 AAC：只有 enca（esds 缺失时）仍能确定是有损
        AppleStreamUtils.StreamPlan enca = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.fillCodecFromInit(enca, box("enca", new byte[28]));
        check("enca 补出 aac", "aac".equals(enca.getCodec()));

        //已有 codec 不被覆盖（主清单选中的档位优先）
        AppleStreamUtils.StreamPlan chosen = new AppleStreamUtils.StreamPlan();
        chosen.setCodec("alac");
        AppleStreamUtils.fillCodecFromInit(chosen, aacInit(2));
        check("不覆盖已有 codec", "alac".equals(chosen.getCodec()));

        //空 init / 无音频盒时保持 null，让 validatePlan 如实报错
        AppleStreamUtils.StreamPlan empty = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.fillCodecFromInit(empty, new byte[]{0, 0, 0, 8, 'f', 't', 'y', 'p'});
        check("认不出时保持 null", empty.getCodec() == null);
    }

    /**
     * 造一个含 esds 的 AAC init：DecoderSpecificInfo(0x05) + 2 字节 AudioSpecificConfig
     */
    private static byte[] aacInit(int aot) {
        //AudioSpecificConfig 两字节：aot(5bit) + freqIndex(4bit) + channel(4bit) + 3bit 填充
        //位布局是高 15 位，最低 3 位不用，所以左移 13 而非 16 进制直接拼
        int asc = (aot << 11) | (4 << 7) | (2 << 3); //aot + 44100Hz(freq=4) + 双声道(ch=2)
        byte[] esdsBody = new byte[]{0, 0, 0, 0, 0x05, 0x02, (byte) (asc >>> 8), (byte) asc};
        byte[] stsdBody = concat(new byte[]{0, 0, 0, 0, 0, 0, 0, 1}, box("esds", esdsBody));
        return box("moov", box("trak", box("mdia", box("minf", box("stbl", box("stsd", stsdBody))))));
    }

    private static byte[] atmosInit() {
        byte[] dec3Body = new byte[4];
        byte[] stsdBody = concat(new byte[]{0, 0, 0, 0, 0, 0, 0, 1}, box("dec3", dec3Body));
        return box("moov", box("trak", box("mdia", box("minf", box("stbl", box("stsd", stsdBody))))));
    }

    /**
     * 媒体清单：init 段、密钥、分片与相对地址补全
     */
    private static void testParseMedia() {
        log.info("\n########## 媒体清单解析 ##########");
        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMedia(plan, MEDIA, MEDIA_BASE);
        log.info("  init = {}（offset={}, length={}）", plan.getInitUrl(), plan.getInitOffset(), plan.getInitLength());
        log.info("  keyMethod = {}，keyUri = {}", plan.getKeyMethod(), plan.getKeyUri());
        for (int i = 0; i < plan.getSegments().size(); i++) {
            AppleStreamUtils.Segment segment = plan.getSegments().get(i);
            log.info("  分片[{}] offset={} length={} url={}", i + 1, segment.getOffset(), segment.getLength(), segment.getUrl());
        }
        long total = AppleStreamUtils.estimateBytes(plan);
        log.info("  估算总大小 = {} 字节", total);
        check("分片数量=3", plan.getSegments().size() == 3);
        check("init 相对地址已补全", "https://audio-ssl.itunes.apple.com/alac/init.mp4".equals(plan.getInitUrl()));
        check("密钥引用正确", "skd://itunes.apple.com/sample-key".equals(plan.getKeyUri()));
        check("加密方式正确", "SAMPLE-AES".equals(plan.getKeyMethod()));
        check("分片地址已补全", plan.getSegments().get(0).getUrl().startsWith("https://audio-ssl.itunes.apple.com/alac/"));
        check("第一个分片 offset=0", plan.getSegments().get(0).getOffset() == 0);
        check("第二个分片 offset=1500", plan.getSegments().get(1).getOffset() == 1500);
        check("第三个分片沿用上一个结束位置 3000", plan.getSegments().get(2).getOffset() == 3000);
        check("总大小 = 800+1500+1500+999", total == 4799);
    }

    /**
     * contentKey：base64 的 16 字节要转成 32 位 hex，本身是 hex 的原样返回
     */
    private static void testHexKey() {
        log.info("\n########## 密钥转换 ##########");
        String base64 = java.util.Base64.getEncoder().encodeToString(new byte[]{0x01, 0x23, 0x45, 0x67,
                (byte) 0x89, (byte) 0xab, (byte) 0xcd, (byte) 0xef, 0x01, 0x23, 0x45, 0x67,
                (byte) 0x89, (byte) 0xab, (byte) 0xcd, (byte) 0xef});
        String hex = AppleStreamUtils.hexKey(base64);
        log.info("  base64={} -> hex={}", base64, hex);
        check("base64 转 hex 正确", "0123456789abcdef0123456789abcdef".equals(hex));
        check("已经是 hex 时原样返回", "0123456789abcdef0123456789abcdef".equals(
                AppleStreamUtils.hexKey("0123456789ABCDEF0123456789ABCDEF")));
        //用户清单里真实出现过的 data:;base64 内嵌密钥（UTF8 编码时是全角字符串，base64 解码 16 字节）
        check("wrapper 内嵌 data 密钥转 hex 正确", "000000001ff477fb001d240b9372657a".equals(
                AppleStreamUtils.hexKey("AAAAAB/0d/sAHSQLk3Jleg==")));
        check("空值返回 null", AppleStreamUtils.hexKey(null) == null);
        check("非法值返回 null", AppleStreamUtils.hexKey("not-a-key") == null);
    }

    /**
     * 未加密的流：没有 EXT-X-KEY，不应该产出密钥，分片也不该有 BYTERANGE
     */
    private static void testPlainStream() {
        log.info("\n########## 未加密流 ##########");
        String media = """
                #EXTM3U
                #EXT-X-MAP:URI="https://cdn.example.com/init.mp4"
                #EXTINF:10,
                https://cdn.example.com/seg1.m4s
                #EXTINF:10,
                https://cdn.example.com/seg2.m4s
                #EXT-X-ENDLIST
                """;
        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMedia(plan, media, null);
        log.info("  keyUri={}，分片={}，总大小={}", plan.getKeyUri(), plan.getSegments().size(), AppleStreamUtils.estimateBytes(plan));
        check("没有密钥引用", plan.getKeyUri() == null);
        check("分片数量=2", plan.getSegments().size() == 2);
        check("无 BYTERANGE 时长度为 -1", plan.getSegments().get(0).getLength() == -1);
        check("无 BYTERANGE 时算不出总大小", AppleStreamUtils.estimateBytes(plan) == -1);
    }

    /**
     * 清单内嵌密钥：data:;base64 形式的不用问 wrapper，本地就能解出 32 位 hex
     */
    private static void testInlineKey() {
        log.info("\n########## 内嵌密钥识别 ##########");
        String inline = "data:;base64,AAAAAB/0d/sAHSQLk3Jleg==";
        check("data: 开头识别为内嵌密钥", AppleStreamUtils.isInlineKey(inline));
        check("skd:// 不是内嵌密钥", !AppleStreamUtils.isInlineKey("skd://itunes.apple.com/sample-key"));
        check("空值不是内嵌密钥", !AppleStreamUtils.isInlineKey(null));
        check("取出 base64 正文", "AAAAAB/0d/sAHSQLk3Jleg==".equals(AppleStreamUtils.inlineKeyBase64(inline)));
        check("data: 但没有逗号时返回 null", AppleStreamUtils.inlineKeyBase64("data:;base64") == null);
        check("非内嵌密钥取正文返回 null", AppleStreamUtils.inlineKeyBase64("skd://xxxx") == null);
        //端到端：用户清单里真实出现过的那条。注意这 16 字节恰好等于 init 里 tenc 的 KID，
        //所以它能转 hex，但拿去解密只会得到噪声（见 testEncryptionHeader 的 keyIsKid 判断）
        String hex = AppleStreamUtils.hexKey(AppleStreamUtils.inlineKeyBase64(inline));
        log.info("  {} -> {}", inline, hex);
        check("内嵌密钥解出 32 位 hex", "000000001ff477fb001d240b9372657a".equals(hex));
        check("解出的密钥长度正好 32", hex != null && hex.length() == 32);
    }

    /**
     * prefetch 密钥（Apple 共享密钥）：wrapper 只接受 adamId=0，传真实 id 会被 400 拒绝
     */
    private static void testPrefetchKey() {
        log.info("\n########## prefetch 密钥 ##########");
        String prefetch = "skd://itunes.apple.com/P000000000/s1/e1";
        check("识别 prefetch 密钥", WrapperLiteApiUtils.isPrefetchKey(prefetch));
        check("普通 skd 不是 prefetch", !WrapperLiteApiUtils.isPrefetchKey("skd://itunes.apple.com/1234567890"));
        check("空值不是 prefetch", !WrapperLiteApiUtils.isPrefetchKey(null));
        log.info("  prefetch -> 请求用 adamId={}", WrapperLiteApiUtils.keyRequestAdamId("536115195", prefetch));
        check("prefetch 时改用 adamId=0", "0".equals(WrapperLiteApiUtils.keyRequestAdamId("536115195", prefetch)));
        check("普通密钥仍用真实 adamId",
                "536115195".equals(WrapperLiteApiUtils.keyRequestAdamId("536115195", "skd://itunes.apple.com/1234567890")));
        check("prefetch 常量与实测值一致",
                "skd://itunes.apple.com/P000000000/s1/e1".equals(WrapperLiteApiUtils.PREFETCH_KEY_URI));
    }

    /**
     * 一份清单里中途换密钥：必须按分片记住每把，不能只取第一条（否则永远拿不到每曲密钥）
     */
    private static void testMultiKey() {
        log.info("\n########## 多密钥清单 ##########");
        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMedia(plan, MEDIA_MULTI_KEY, MEDIA_BASE);
        String prefetch = "skd://itunes.apple.com/P000000000/s1/e1";
        String perSong = "skd://itunes.apple.com/p1235934436/c6";
        log.info("  分片数={}，第一片 key={}，第二片 key={}", plan.getSegments().size(),
                plan.getSegments().get(0).getKeyUri(), plan.getSegments().get(1).getKeyUri());
        check("分片数量=3", plan.getSegments().size() == 3);
        check("第一个分片用 prefetch 密钥", prefetch.equals(plan.getSegments().get(0).getKeyUri()));
        check("第二个分片起切换成每曲密钥", perSong.equals(plan.getSegments().get(1).getKeyUri()));
        check("第三个分片沿用每曲密钥", perSong.equals(plan.getSegments().get(2).getKeyUri()));
        check("标记为多密钥", plan.isKeyMulti());
        check("keyMethod=SAMPLE-AES", "SAMPLE-AES".equals(plan.getKeyMethod()));

        java.util.Map<String, Integer> usage = AppleStreamUtils.keyUsage(plan);
        log.info("  密钥覆盖：{}", usage);
        check("prefetch 覆盖 1 片", Integer.valueOf(1).equals(usage.get(prefetch)));
        check("每曲密钥覆盖 2 片", Integer.valueOf(2).equals(usage.get(perSong)));
        check("主密钥取覆盖最多的那把（每曲密钥）", perSong.equals(AppleStreamUtils.primaryKeyUri(usage)));
    }

    /**
     * 解析 init 段的 tenc：KID 是「密钥编号」，绝不能当解密密钥用
     * <p>真实案例：536115195 的 tenc KID = 000000001ff477fb001d240b9372657a，
     * /plan 返回的 decryptionKey 也是它，ffmpeg 解完 12802 个样本后每帧首字节分布完全均匀（8 种取值各 12.5%），
     * 说明解出来是噪声而不是 AAC。</p>
     */
    private static void testEncryptionHeader() {
        log.info("\n########## init 段 tenc/KID ##########");
        String kid = "000000001ff477fb001d240b9372657a";
        byte[] init = buildInit(kid, 8);

        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        plan.setDecryptionKey(kid);
        AppleStreamUtils.EncryptionInfo info = AppleStreamUtils.parseRecipient(init);
        check("能从 stsd/enca/sinf/schi 里找到 tenc", info != null);
        if (info == null) {
            return;
        }
        log.info("  KID={}，IV长度={}，方案={}", info.getKid(), info.getPerSampleIvSize(), info.getScheme());
        check("KID 解析正确", kid.equals(info.getKid()));
        check("per_sample_IV_size=8", info.getPerSampleIvSize() == 8);
        check("schm 方案是 cenc", "cenc".equals(info.getScheme()));

        AppleStreamUtils.applyEncryptionInfo(plan, info);
        check("密钥等于 KID 时打 keyIsKid 标记", plan.isKeyIsKid());
        check("notes 里点明这不是内容密钥",
                plan.getNotes().stream().anyMatch(n -> n.contains("default_KID")));

        //密钥和 KID 不同（真实内容密钥）时不该误报
        AppleStreamUtils.StreamPlan real = new AppleStreamUtils.StreamPlan();
        real.setDecryptionKey("0123456789abcdef0123456789abcdef");
        AppleStreamUtils.applyEncryptionInfo(real, info);
        check("正常密钥不误报", !real.isKeyIsKid());

        //subsample：saiz=16 > IV=8，说明每样本带 8 字节子样本信息
        info.setSampleInfoSize(16);
        AppleStreamUtils.StreamPlan sub = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.applyEncryptionInfo(sub, info);
        check("subsample 部分加密会写进 notes",
                sub.getNotes().stream().anyMatch(n -> n.contains("subsample")));

        check("没有 tenc 的 init 返回 null", AppleStreamUtils.parseRecipient(buildInitWithoutTenc()) == null);
    }

    /**
     * cbcs（alac / HLS SAMPLE-AES）的 tenc：version=1、per_sample_IV_size=0、IV 在 constant IV 里
     * <p>v1 比 v0 少一个 reserved 字节、多一个 pattern 字节，偏移算错时 KID 会被挤歪一字节，
     * 表现就是「每样本 1 字节 IV」这种不可能的值。</p>
     */
    private static void testTencCbcs() {
        log.info("\n########## cbcs（alac/SAMPLE-AES）的 tenc ##########");
        String kid = "00000000000000000000000000000001";
        String iv = "0123456789abcdef0123456789abcdef";
        AppleStreamUtils.EncryptionInfo info = AppleStreamUtils.parseRecipient(buildInitCbcs(kid, 1, 9, iv));
        check("v1 的 tenc 能解析出来", info != null);
        if (info == null) {
            return;
        }
        log.info("  scheme={} crypt/skip={}/{} ivSize={} constantIv={}",
                info.getScheme(), info.getCryptByteBlock(), info.getSkipByteBlock(),
                info.getPerSampleIvSize(), info.getConstantIv());
        check("KID 没被 pattern 字节挤歪", kid.equals(info.getKid()));
        check("schm 是 cbcs", "cbcs".equals(info.getScheme()));
        check("crypt/skip = 1/9", info.getCryptByteBlock() == 1 && info.getSkipByteBlock() == 9);
        check("cbcs 的 per_sample_IV_size = 0", info.getPerSampleIvSize() == 0);
        check("constant IV 解析正确", iv.equals(info.getConstantIv()));

        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        plan.setDecryptionKey("00112233445566778899aabbccddeeff");
        AppleStreamUtils.applyEncryptionInfo(plan, info);
        check("cbcs 会提示改用 mp4decrypt",
                plan.getNotes().stream().anyMatch(n -> n.contains("cbcs") && n.contains("mp4decrypt")));
    }

    /**
     * 造一个最小 init 段：moov/trak/mdia/minf/stbl/stsd/enca(+28)/sinf/schm+schi/tenc
     *
     * @param kid 16 字节 KID 的 hex
     * @param iv  每样本 IV 长度
     */
    private static byte[] buildInit(String kid, int iv) {
        byte[] tencBody = new byte[24];
        tencBody[0] = 0;      //version=0
        tencBody[4] = 0;      //reserved
        tencBody[5] = 0;      //pattern: cenc(0/0)
        tencBody[6] = 1;      //isProtected
        tencBody[7] = (byte) iv;
        byte[] kidBytes = new byte[16];
        for (int i = 0; i < 16; i++) {
            kidBytes[i] = (byte) Integer.parseInt(kid.substring(i * 2, i * 2 + 2), 16);
        }
        System.arraycopy(kidBytes, 0, tencBody, 8, 16);
        return wrapInit(tencBody, "cenc");
    }

    /**
     * 造 cbcs（HLS SAMPLE-AES）的 init：tenc version=1，per_sample_IV_size=0，IV 走 constant IV
     *
     * @param kid            16 字节 KID 的 hex
     * @param crypt          每个 pattern 周期里加密的块数
     * @param skip           跳过的块数
     * @param constantIvHex  16 字节 constant IV 的 hex
     */
    private static byte[] buildInitCbcs(String kid, int crypt, int skip, String constantIvHex) {
        byte[] tencBody = new byte[41];
        tencBody[0] = 1;                              //version=1（FullBox 的 version 是首字节，[1..3] 是 flags）
        tencBody[4] = 0;                              //reserved
        tencBody[5] = (byte) ((crypt << 4) | skip);   //pattern
        tencBody[6] = 1;                              //isProtected
        tencBody[7] = 0;                              //per_sample_IV_size=0
        System.arraycopy(hexBytes(kid), 0, tencBody, 8, 16);
        tencBody[24] = 16;                            //default_constant_IV_size
        System.arraycopy(hexBytes(constantIvHex), 0, tencBody, 25, 16);
        return wrapInit(tencBody, "cbcs");
    }

    private static byte[] wrapInit(byte[] tencBody, String scheme) {
        byte[] tenc = box("tenc", tencBody);
        byte[] schi = box("schi", tenc);
        byte[] schmBody = new byte[12];
        System.arraycopy(scheme.getBytes(), 0, schmBody, 4, 4);
        byte[] schm = box("schm", schmBody);
        byte[] frmaBody = new byte[4];
        System.arraycopy("mp4a".getBytes(), 0, frmaBody, 0, 4);
        byte[] frma = box("frma", frmaBody);
        byte[] sinf = box("sinf", concat(frma, schm, schi));

        //enca = 8 字节头 + 28 字节 AudioSampleEntry 固定字段 + sinf
        byte[] fixed = new byte[28];
        fixed[7] = 1;         //data_reference_index
        byte[] encaBody = concat(fixed, sinf);
        byte[] enca = box("enca", encaBody);

        byte[] stsdBody = concat(new byte[]{0, 0, 0, 0, 0, 0, 0, 1}, enca);
        byte[] stbl = box("stbl", box("stsd", stsdBody));
        byte[] minf = box("minf", stbl);
        byte[] mdia = box("mdia", minf);
        byte[] trak = box("trak", mdia);
        return box("moov", trak);
    }

    /**
     * 未加密的 init：stsd 里是普通 mp4a，没有 sinf/tenc
     */
    private static byte[] buildInitWithoutTenc() {
        byte[] fixed = new byte[28];
        byte[] enca = box("mp4a", fixed);
        byte[] stsdBody = concat(new byte[]{0, 0, 0, 0, 0, 0, 0, 1}, enca);
        byte[] stbl = box("stbl", box("stsd", stsdBody));
        return box("moov", box("trak", box("mdia", box("minf", stbl))));
    }

    private static byte[] hexBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static byte[] box(String type, byte[] payload) {
        byte[] out = new byte[8 + payload.length];
        int size = out.length;
        out[0] = (byte) (size >>> 24);
        out[1] = (byte) (size >>> 16);
        out[2] = (byte) (size >>> 8);
        out[3] = (byte) size;
        System.arraycopy(type.getBytes(), 0, out, 4, 4);
        System.arraycopy(payload, 0, out, 8, payload.length);
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] part : parts) {
            total += part.length;
        }
        byte[] out = new byte[total];
        int p = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, p, part.length);
            p += part.length;
        }
        return out;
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
