package com.sqmusicplus.v3.plug.apple.utils;

import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.base.enums.PlugBrType;import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.utils.DownloadUtils;
import com.sqmusicplus.v3.utils.SafeFileUtil;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @Classname AppleStreamUtils
 * @Description Apple Music 音频流解析 / 下载 / 解密（本地联调用）
 * <p>链路是 wrapper-lite 那套，不涉及项目其它插件：</p>
 * <ol>
 *     <li>{@code GET /m3u8?adamId=} 拿播放列表（主清单里每个 {@code #EXT-X-STREAM-INF}
 *         对应一种音质，音频流的真正清单在 {@code #EXT-X-MEDIA} 的 URI 上）；</li>
 *     <li>按音质挑一条，拉 media playlist，解析 {@code #EXT-X-MAP}（init 段）、
 *         {@code #EXT-X-KEY}（skd:// 密钥引用）与分片（含 {@code #EXT-X-BYTERANGE}）；</li>
 *     <li>{@code GET /key?adamId=&uri=} 换 contentKey（base64 的 16 字节）；</li>
 *     <li>init + 分片按顺序拼接就是完整加密文件，{@code ffmpeg -decryption_key <hex>} 解出明文。</li>
 * </ol>
 * <p>这里只做「拿到东西 + 会算参数」，怎么下、下到哪由调用方决定：
 * 服务端流式下发见 {@code AppleStreamController}，本地脚本可以直接照 {@link StreamPlan} 里的字段来。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/3
 * @Created by SQ
 */
@Slf4j
public final class AppleStreamUtils {

    /**
     * 拉清单/分片用，读超时给足（分片是 CDN 直连）
     */
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();

    /**
     * m3u8 标签属性：KEY="VALUE" 形式
     */
    private static final Pattern ATTR_PATTERN = Pattern.compile("([A-Za-z0-9-]+)=\"([^\"]*)\"");

    /**
     * 不带引号的属性（{@code BANDWIDTH=1234567}、{@code TYPE=AUDIO}、{@code METHOD=SAMPLE-AES}）
     */
    private static final Pattern ATTR_BARE_PATTERN = Pattern.compile("([A-Za-z0-9-]+)=([^,\"]+)");

    /**
     * EXT-X-KEY 的 METHOD 不带引号，单独抠
     */
    private static final Pattern METHOD_PATTERN = Pattern.compile("METHOD=([^,\"]+)");

    /**
     * 音质（{@link PlugBrType} 的 value）到清单里可能出现写法的映射
     */
    private static final Map<String, List<String>> CODEC_ALIAS = new LinkedHashMap<>();

    /**
     * mp4 容器类盒子（解析 init 段找 tenc 时要往里钻）
     */
    private static final Set<String> CONTAINER_TYPES = Set.of("moov", "trak", "mdia", "minf", "stbl",
            "dinf", "sinf", "schi", "edts", "udta", "mvex", "moof", "traf", "mfra", "meta", "ilst");

    static {
        CODEC_ALIAS.put("alac", List.of("alac"));
        //高解析无损在清单里和普通无损同名（都是 alac），靠带宽/init 参数区分
        CODEC_ALIAS.put("alac-hires", List.of("alac"));
        CODEC_ALIAS.put("aac", List.of("aac", "mp4a.40.2"));
        CODEC_ALIAS.put("aac-he", List.of("aac-he", "aac_he", "mp4a.40.5"));
        CODEC_ALIAS.put("aac-legacy", List.of("aac-legacy", "aac_legacy"));
        CODEC_ALIAS.put("atmos", List.of("atmos", "ec-3", "eac3"));
        CODEC_ALIAS.put("ac3", List.of("ac3", "ac-3", "ec-3"));
        CODEC_ALIAS.put("aac-binaural", List.of("binaural"));
        CODEC_ALIAS.put("aac-downmix", List.of("downmix"));
    }

    /**
     * alac 变体按带宽粗分无损/高解析的阈值（EXT-X-STREAM-INF 的 BANDWIDTH，单位 bit/s）
     * <p>无损最高 24bit/48kHz，实测 1~2.5Mbps；高解析 24bit/96kHz 以上，一般 4Mbps 起。
     * 这只是选变体时的倾向，真正的档位以 init 里 alac 参数为准。</p>
     */
    private static final long HIRES_BANDWIDTH = 3_000_000L;

    private AppleStreamUtils() {
    }

    // ================================================================ 解析

    /**
     * 解析出「怎么下、怎么解」的完整计划
     * <p>wrapper /m3u8 的 data.m3u8 是<b>带签名的清单 URL</b>（不是清单文本，wrapper 源码
     * {@code PlaybackAsset.URLString()} 的返回值）；要拿清单文本得再 GET 一次这个 URL。
     * /webplayback 返回的才是清单文本，但那种清单分片是相对路径（基准 URL 在 Apple 响应里，
     * wrapper 不给），下不了，只能当「/m3u8 没通」的信号。</p>
     *
     * @param adamId        歌曲 id
     * @param qualityValue  目标音质（{@link PlugBrType#getValue()}，如 alac/aac/atmos），可空=用清单第一条
     * @return 计划；wrapper 不可用或歌曲不可播时抛 {@link IOException}
     */
    public static StreamPlan resolve(String adamId, String qualityValue) throws IOException {
        if (StringUtils.isBlank(adamId)) {
            throw new IOException("adamId 不能为空");
        }
        StreamPlan plan = new StreamPlan();
        plan.setAdamId(adamId.trim());
        plan.setRequestedQuality(qualityValue);
        AppleDownloadTrace.info("开始解析播放清单：adamId={}，请求音质={}，wrapper={}",
                adamId.trim(), qualityValue, WrapperLiteApiUtils.resolveApiUrl());

        long wrapperStart = System.nanoTime();
        String master = WrapperLiteApiUtils.m3u8(adamId.trim());
        AppleDownloadTrace.mark("wrapper /m3u8", wrapperStart);
        AppleDownloadTrace.info("wrapper /m3u8 返回：{}",
                StringUtils.isBlank(master) ? "空" : AppleDownloadTrace.abbr(master, 300));
        if (StringUtils.isBlank(master)) {
            //wrapper 首次取 playback lease 要去 Apple 申请，实测会卡十几秒甚至直接失败；
            //它拿到之后会自己缓存，所以立刻重试一次通常就能成功。
            //（NAS 日志实证：08:49:58 请求 /m3u8 → 08:50:10 才回落 /webplayback，间隔 12 秒）
            AppleDownloadTrace.warn("wrapper /m3u8 首次未返回清单地址，重试一次，adamId={}", adamId);
            wrapperStart = System.nanoTime();
            master = WrapperLiteApiUtils.m3u8(adamId.trim());
            AppleDownloadTrace.mark("wrapper /m3u8 重试", wrapperStart);
            AppleDownloadTrace.info("wrapper /m3u8 重试返回：{}",
                    StringUtils.isBlank(master) ? "仍为空" : AppleDownloadTrace.abbr(master, 300));
        }
        String source = "/m3u8";
        if (isPlaylistUrl(master)) {
            //wrapper /m3u8 正常路径：返回的是清单地址，签名的，直接 GET 就是清单文本（裸请求即可）
            String playlistUrl = master.trim();
            plan.setPlaylistUrl(playlistUrl);
            long fetchStart = System.nanoTime();
            String text = fetchText(playlistUrl);
            AppleDownloadTrace.mark("拉取主清单", fetchStart);
            AppleDownloadTrace.info("主清单文本：{}", AppleDownloadTrace.abbr(text, 260));
            if (StringUtils.isBlank(text)) {
                throw new IOException("清单 URL 拉不下来：" + playlistUrl + "（签名可能过期，重试一次 /plan）");
            }
            master = text;
        } else if (StringUtils.isNotBlank(master)) {
            //wrapper /m3u8 返回的不是 URL：老版本行为，按清单文本处理
            source = "/m3u8(文本)";
        } else {
            //兜底 /webplayback。注意它和 /m3u8 一样有两种返回形态：
            //  a) 清单文本（分片是相对路径，需要基准 URL 才能补全）
            //  b) 清单地址（形如 https://aod-ssl.itunes.apple.com/.../mzaf_xxx.rphq.aac.wa.m3u8）
            //老代码只按 a) 处理，b) 会把那唯一一行 URL 当成“唯一的分片”，于是 segmentCount=1、
            //init/密钥全空、totalBytes=-1，看上去像“片段变少了”。
            master = WrapperLiteApiUtils.webplayback(adamId.trim());
            source = "/webplayback";
            AppleDownloadTrace.warn("已回落 /webplayback（音质由 wrapper 决定，alac 请求多半会降级），返回：{}",
                    StringUtils.isBlank(master) ? "空" : AppleDownloadTrace.abbr(master, 300));
            if (StringUtils.isNotBlank(master)) {
                plan.getNotes().add("wrapper /m3u8 没返回清单地址，已回落 /webplayback：音质由 wrapper 决定，"
                        + "一般是 aac（切不到 alac）；要 alac 得先让 /m3u8 通（多为 wrapper 登录态/订阅问题）");
                if (isPlaylistUrl(master)) {
                    //返回的也是清单地址：再 GET 一次，拿到真正的媒体清单（含 EXT-X-KEY/EXT-X-MAP/分片）
                    String url = master.trim();
                    plan.setPlaylistUrl(url);
                    String text = fetchText(url);
                    if (StringUtils.isBlank(text)) {
                        throw new IOException("/webplayback 返回的清单地址拉不下来：" + url
                                + "（签名过期就重试一次 /plan）");
                    }
                    master = text;
                    plan.getNotes().add("/webplayback 返回的是清单地址，已二次拉取：" + url);
                }
            }
        }
        if (StringUtils.isBlank(master)) {
            throw new IOException("wrapper-lite 没返回播放列表（服务不可达 / 未登录 / 歌曲不可播），检查 plug.apple.wrapperurl 与 wrapper 登录态");
        }
        plan.setPlaylistSource(source);
        plan.setMasterM3u8(master);
        AppleDownloadTrace.info("清单来源确定：{}，主清单 {} 字符", source, master.length());

        parseMaster(plan, master);
        AppleDownloadTrace.info("主清单解析：变体 {} 个，音频组 {} 个",
                plan.getVariants().size(), plan.getAudioGroups().size());
        if (!plan.getVariants().isEmpty()) {
            Variant chosen = chooseVariant(plan, qualityValue);
            plan.setCodec(codecOf(chosen));
            //变体里的音频流地址可能是相对路径，基准是清单 URL（/m3u8 正常路径时才有）
            String target = absolute(playlistUrlOf(plan, chosen), plan.getPlaylistUrl());
            plan.setPlaylistUrl(target);
            AppleDownloadTrace.info("选中变体：codec={}，bandwidth={}，清单={}",
                    plan.getCodec(), chosen.getBandwidth(), target);
            if (!isAbsolute(target)) {
                throw new IOException("音频流清单地址是相对路径（" + target + "）且没有基准 URL，无法继续；"
                        + "这通常说明 wrapper /m3u8 没按 URL 返回，看 wrapper 日志");
            }
            long mediaStart = System.nanoTime();
            String mediaText = fetchText(target);
            AppleDownloadTrace.mark("拉取媒体清单", mediaStart);
            if (StringUtils.isBlank(mediaText)) {
                throw new IOException("音频流清单拉不下来：" + target);
            }
            plan.setPlaylistM3u8(mediaText);
            AppleDownloadTrace.info("媒体清单文本：{}", AppleDownloadTrace.abbr(mediaText, 400));
        } else {
            plan.getNotes().add("返回的是媒体清单（没有 EXT-X-STREAM-INF），音质由 wrapper 决定，无法按 quality 切换");
            plan.setPlaylistM3u8(master);
            AppleDownloadTrace.warn("清单里没有 EXT-X-STREAM-INF：直接按媒体清单处理，音质无法按请求切换");
        }

        parseMedia(plan, plan.getPlaylistM3u8(), plan.getPlaylistUrl());
        AppleDownloadTrace.info("媒体清单解析：分片 {} 个，init={}，keyMethod={}，keyUri={}",
                plan.getSegments().size(), AppleDownloadTrace.abbr(plan.getInitUrl(), 160),
                plan.getKeyMethod(), plan.getKeyUri());
        if (plan.getSegments().isEmpty()) {
            throw new IOException("media playlist 里没有分片，清单内容：" + head(plan.getPlaylistM3u8()));
        }
        //分片相对路径没法下：明确报错，别等下载时再炸出看不懂的 500
        if (StringUtils.isNotBlank(plan.getInitUrl()) && !isAbsolute(plan.getInitUrl())) {
            throw new IOException("init 段地址是相对路径（" + plan.getInitUrl() + "），清单没有基准 URL，无法下载（/webplayback 清单的已知限制）");
        }
        for (Segment segment : plan.getSegments()) {
            if (!isAbsolute(segment.getUrl())) {
                throw new IOException("分片地址是相对路径（" + segment.getUrl() + "），清单没有基准 URL，无法下载；"
                        + "wrapper /m3u8 应返回清单地址而不是文本，检查 wrapper 版本（需要 1.0.0+ 的 lite 分支）");
            }
        }
        plan.setTotalBytes(estimateBytes(plan));
        if (plan.getTotalBytes() <= 0) {
            plan.getNotes().add("分片没有 EXT-X-BYTERANGE，总大小要下完才知道");
        }
        if (plan.getKeyMethod() == null || "NONE".equalsIgnoreCase(plan.getKeyMethod())) {
            plan.getNotes().add("清单里没有 EXT-X-KEY，流未加密，下载下来就是明文");
        } else if (!plan.getSegments().isEmpty() && StringUtils.isBlank(plan.getSegments().get(0).getKeyUri())
                && StringUtils.isBlank(plan.getKeyUri())) {
            plan.getNotes().add("清单里没有 EXT-X-KEY，流未加密，下载下来就是明文");
        } else {
            resolveKeys(plan, adamId);
        }
        if ("SAMPLE-AES".equalsIgnoreCase(plan.getKeyMethod())) {
            plan.getNotes().add("keyMethod=SAMPLE-AES 说明是 cbcs（不是 cenc）：ffmpeg -decryption_key 按 cenc 解会得到噪声，"
                    + "要用 mp4decrypt 或按 encryption 里的 crypt/skip + constantIv 自己解");
        }
        inspectEncryption(plan);
        return plan;
    }

    /**
     * 读 init / 首个分片的加密头（{@code tenc}、{@code saiz}/{@code senc}），补齐「这把 key 到底是不是内容密钥」的判断
     * <p>Apple 的 fMP4 里 {@code tenc.default_KID} 只是密钥标识，<b>不是</b>解密密钥。但 wrapper 在某些路径
     * （尤其是 /webplayback 的 {@code data:} 内嵌密钥）会把 KID 当成密钥塞进清单，于是 /plan 里
     * {@code decryptionKey} 看起来是 32 位 hex、ffmpeg 也不报错，解出来却是纯噪声。</p>
     * <p>这里把 KID 抠出来和密钥比对：相等就直接在 notes 里点明「这不是内容密钥」。顺带把
     * 每样本 IV 长度、是否 subsample 部分加密一起返回，方便排查。</p>
     *
     * @param plan 已解析的计划（initUrl 为空或拉不到时静默跳过）
     */
    static void inspectEncryption(StreamPlan plan) {
        if (StringUtils.isBlank(plan.getInitUrl())) {
            //没有 EXT-X-MAP：要么是普通（非 fMP4）清单，要么清单解析漏了 init，两种都不能下"自检通过"的结论
            plan.getNotes().add("清单里没有 init 段（EXT-X-MAP），没法做 KID 自检："
                    + "keyIsKid=false 不代表密钥没问题，解密后仍要听一下或者用帧分布验证");
            return;
        }
        byte[] init = fetchBytes(plan.getInitUrl(), plan.getInitOffset(), plan.getInitLength(), false);
        if (init == null || init.length == 0) {
            plan.getNotes().add("init 段拉不下来，跳过 KID/加密参数检查（keyIsKid=false 不代表密钥没问题）："
                    + plan.getInitUrl());
            return;
        }
        //无损两档在清单里同名，位深/采样率只写在 init 的 alac magic cookie 里
        fillAlacInfo(plan, init);
        //wrapper 直接返回单条媒体清单（没有 EXT-X-STREAM-INF/CODECS）时 codec 是空的，
        //这里从 init 的 esds/dec3 补出编码器，否则 validatePlan 会以"没解析出编码器"拒掉整个下载
        if (StringUtils.isBlank(plan.getCodec())) {
            fillCodecFromInit(plan, init);
        }
        EncryptionInfo info = parseRecipient(init);
        if (info == null) {
            plan.getNotes().add("init 段里没有 tenc（未加密流，或加密信息没写在 init 里），跳过 KID 自检");
            return;
        }
        plan.setEncryptionChecked(true);
        plan.setEncryption(info);
        fillSubsampleInfo(plan, info);
        applyEncryptionInfo(plan, info);
    }

    /**
     * 从 init 段的 {@code alac} magic cookie 里读位深/采样率，用来区分无损与高解析无损
     * <p>Apple 的清单里两档都叫 alac，选变体时只能按带宽猜；真正的档位只有 ALACSpecificConfig
     * 能说清楚：≤48kHz 是无损，&gt;48kHz 是高解析。加密流的 alac 盒在 {@code sinf/schi} 下，
     * {@link #findDeep} 一样能找到。</p>
     * <p>ALACSpecificConfig 结构：version/flags(4) frameLength(4) compatibleVersion(1)
     * bitDepth(1) pb(1) mb(1) kb(1) numChannels(1) maxRun(2) maxFrameBytes(4) avgBitRate(4) sampleRate(4)。</p>
     *
     * @param plan 计划
     * @param init init 段字节
     */
    static void fillAlacInfo(StreamPlan plan, byte[] init) {
        Box alac = findDeep(init, 0, init.length, "alac");
        if (alac == null || alac.body() + 28 > alac.end()) {
            return;
        }
        int bitDepth = init[alac.body() + 9] & 0xFF;
        long sampleRate = readU32(init, alac.body() + 24);
        if (sampleRate <= 0 || sampleRate > 768_000) {
            return;
        }
        plan.setAlacBitDepth(bitDepth);
        plan.setAlacSampleRate((int) sampleRate);
        boolean hires = sampleRate > 48_000;
        plan.getNotes().add("init 里的 alac 参数：" + bitDepth + "bit/" + sampleRate + "Hz → "
                + (hires ? "高解析无损（>48kHz）" : "无损（≤48kHz）"));
        //带宽猜错时以 init 为准，把编码器改成实际档位
        if (hires && "alac".equals(plan.getCodec())) {
            plan.setCodec("alac-hires");
        }
    }

    /**
     * 单条媒体清单（wrapper 直出、没有 EXT-X-STREAM-INF/CODECS）时从 init 段补出编码器。
     * <p>alac 由 {@link #fillAlacInfo} 处理，这里补 AAC / HE-AAC / Atmos：
     * esds 里的 AudioSpecificConfig 前 5 位 aot，5/29 是 SBR（HE-AAC），其余按 AAC-LC；
     * dec3 是 E-AC-3（全景声）。只在 codec 为空时填，不覆盖主清单选中的档位。</p>
     */
    static void fillCodecFromInit(StreamPlan plan, byte[] init) {
        if (init == null || init.length == 0 || StringUtils.isNotBlank(plan.getCodec())) {
            return;
        }
        Box esds = findDeep(init, 0, init.length, "esds");
        if (esds != null) {
            plan.setCodec(isHeAac(init, esds) ? "aac-he" : "aac");
        } else if (findDeep(init, 0, init.length, "dec3") != null) {
            plan.setCodec("atmos");
        } else if (findDeep(init, 0, init.length, "mp4a") != null
                || findDeep(init, 0, init.length, "enca") != null) {
            //有 sample entry 但没有 esds：至少能确定是有损 AAC，采样率未知
            plan.setCodec("aac");
        }
        if (StringUtils.isNotBlank(plan.getCodec())) {
            plan.getNotes().add("清单没有 CODECS，从 init 补出编码器 " + plan.getCodec());
        }
    }

    /**
     * 从 esds 的 DecoderSpecificInfo(0x05) 里读 AudioSpecificConfig 的 aot：5/29 是 SBR（HE-AAC）。
     * <p>和 {@code AppleQualityUtils.parseAsc} 同一套「扫 0x05 标签」的取法，这里只判断 aot。</p>
     */
    private static boolean isHeAac(byte[] data, Box esds) {
        int end = Math.min(esds.end(), data.length);
        //标签后至少要能放下 1 字节长度 + 2 字节 ASC，故 i < end - 2
        for (int i = Math.max(esds.body(), 0); i < end - 2; i++) {
            if ((data[i] & 0xFF) != 0x05) {
                continue;
            }
            int p = i + 1;
            int length = 0;
            boolean ok = false;
            //长度是 7bit 变长编码，最多 4 字节
            for (int n = 0; n < 4 && p < end; n++) {
                int b = data[p++] & 0xFF;
                length = (length << 7) | (b & 0x7F);
                if ((b & 0x80) == 0) {
                    ok = true;
                    break;
                }
            }
            if (!ok || length < 2 || p + 1 >= end) {
                continue;
            }
            int asc = ((data[p] & 0xFF) << 8) | (data[p + 1] & 0xFF);
            int aot = (asc >> 11) & 0x1F;
            return aot == 5 || aot == 29;
        }
        return false;
    }

    /**
     * 把加密头信息落到计划上：KID 与密钥相同要明确告警，subsample 部分加密要说明 ffmpeg 能处理
     *
     * @param plan 计划
     * @param info 已解析的加密头
     */
    static void applyEncryptionInfo(StreamPlan plan, EncryptionInfo info) {
        if (info == null) {
            return;
        }
        if (StringUtils.isNotBlank(info.getKid()) && info.getKid().equalsIgnoreCase(plan.getDecryptionKey())) {
            plan.setKeyIsKid(true);
            plan.getNotes().add("⚠ 拿到的「解密密钥」和 init 里 tenc 的 default_KID 完全一致（" + info.getKid()
                    + "），KID 只是密钥编号、不是密钥本身：用它解出来是均匀随机字节（听感是纯噪声/爆音，"
                    + "ffmpeg 会报 Sample rate index in PCE / aac bitstream error，但退出码仍是 0）。"
                    + "说明 wrapper 这条路径没换到真正的内容密钥，别浪费时间调 ffmpeg 参数。");
            plan.getNotes().add("下一步：走 wrapper /m3u8（enhancedHls，EXT-X-KEY 是 skd:// 每曲密钥）而不是 /webplayback；"
                    + "/webplayback 的 data: 内嵌密钥在拿不到 FairPlay 内容密钥时会退化成 KID");
        }
        boolean cbcs = "cbcs".equalsIgnoreCase(info.getScheme());
        if (cbcs) {
            int block = info.getCryptByteBlock() + info.getSkipByteBlock();
            plan.getNotes().add("加密方案是 cbcs（HLS 的 SAMPLE-AES，AES-CBC + pattern 加密），不是 cenc："
                    + "crypt/skip = " + info.getCryptByteBlock() + "/" + info.getSkipByteBlock()
                    + "，每 " + block * 16 + " 字节只加密前 " + info.getCryptByteBlock() * 16 + " 字节；"
                    + (info.getPerSampleIvSize() == 0
                    ? "每样本没有独立 IV，用 tenc 里的 constant IV（" + info.getConstantIv() + "）"
                    : "每样本 " + info.getPerSampleIvSize() + " 字节 IV")
                    + "。ffmpeg 的 mov 解密按 cenc 处理，遇到 cbcs 会解成噪声，必须用支持 cbcs 的工具"
                    + "（mp4decrypt 或按上面参数自实现）");
        } else if (info.getPerSampleIvSize() > 0 && info.getSampleInfoSize() > info.getPerSampleIvSize()) {
            int extra = info.getSampleInfoSize() - info.getPerSampleIvSize();
            plan.getNotes().add("加密方式是 cenc + subsample 部分加密：每样本 " + info.getPerSampleIvSize()
                    + " 字节 IV + " + extra + " 字节子样本信息（" + info.getSampleInfoSize()
                    + " 字节/样本），只加密样本的一部分。ffmpeg -decryption_key 能正确处理，不需要额外参数");
        }
    }

    /**
     * 从第一个分片的 {@code moof} 里读 {@code saiz}/{@code senc}，补齐「每样本信息多少字节、是不是部分加密」
     * <p>{@code saiz} 的 default_sample_info_size 如果大于 IV 长度，多出来的就是 subsample 信息
     * （subsample_count + 每个子样本的 clear/encrypted 字节数），说明这条流只加密样本的一部分。</p>
     */
    private static void fillSubsampleInfo(StreamPlan plan, EncryptionInfo info) {
        if (plan.getSegments().isEmpty()) {
            return;
        }
        Segment first = plan.getSegments().get(0);
        long offset = first.getOffset() > 0 ? first.getOffset() : 0;
        //moof 一般几 KB，取 64KB 足够覆盖 moof + senc
        byte[] head = fetchBytes(first.getUrl(), offset, 64 * 1024, false);
        if (head == null || head.length == 0) {
            return;
        }
        Box saiz = findDeep(head, 0, head.length, "saiz");
        if (saiz != null && saiz.body() + 9 <= saiz.end()) {
            info.setSampleInfoSize(head[saiz.body() + 4] & 0xFF);
            info.setSampleCount((int) readU32(head, saiz.body() + 5));
        }
        Box senc = findDeep(head, 0, head.length, "senc");
        int infoSize = info.getSampleInfoSize() > 0 ? info.getSampleInfoSize() : 0;
        if (senc != null && infoSize > 0 && senc.body() + 8 + infoSize <= senc.end()) {
            int p = senc.body() + 8;
            int subsampleCount = ((head[p + info.getPerSampleIvSize()] & 0xFF) << 8)
                    | (head[p + info.getPerSampleIvSize() + 1] & 0xFF);
            if (subsampleCount > 0 && info.getPerSampleIvSize() + 2 + 6 <= infoSize) {
                int q = p + info.getPerSampleIvSize() + 2;
                info.setFirstSampleClear(((head[q] & 0xFF) << 8) | (head[q + 1] & 0xFF));
                info.setFirstSampleEncrypted((int) readU32(head, q + 2));
            }
        }
    }

    /**
     * 从 init 段里抠 {@code stsd/enca/sinf/schi/tenc}（KID、每样本 IV 长度、schm 方案）
     *
     * @param init init 段字节
     * @return 解析结果；没有 tenc 时返回 null（未加密流）
     */
    static EncryptionInfo parseRecipient(byte[] init) {
        Box tenc = findDeep(init, 0, init.length, "tenc");
        if (tenc == null) {
            return null;
        }
        int version = init[tenc.body()] & 0xFF;
        int p = tenc.body() + 4;
        //tenc 固定结构：reserved(1) 之后，v0 再来一个 reserved，v1 换成 crypt/skip 的 pattern 字节
        //这里之前按「v0 才多跳 1 字节」写，v0/v1 都会错位一字节，把 KID 首字节读成 IV 长度
        p += 1;
        int crypt = 0;
        int skip = 0;
        if (version == 0) {
            p += 1;
        } else {
            int pattern = init[p++] & 0xFF;
            crypt = (pattern >> 4) & 0x0F;
            skip = pattern & 0x0F;
        }
        int isProtected = init[p++] & 0xFF;
        int ivSize = init[p++] & 0xFF;
        EncryptionInfo info = new EncryptionInfo();
        info.setCryptByteBlock(crypt);
        info.setSkipByteBlock(skip);
        info.setProtectedSample(isProtected == 1);
        info.setPerSampleIvSize(ivSize);
        if (p + 16 <= tenc.end()) {
            info.setKid(hexOf(init, p, 16));
            p += 16;
        }
        //cbcs 的每样本 IV 长度为 0，IV 是 tenc 里带的 constant IV（isProtected=1 且 ivSize=0 时才有）
        if (isProtected == 1 && ivSize == 0 && p < tenc.end()) {
            int constantSize = init[p++] & 0xFF;
            if (constantSize > 0 && p + constantSize <= tenc.end()) {
                info.setConstantIvSize(constantSize);
                info.setConstantIv(hexOf(init, p, constantSize));
            }
        }
        Box schm = findDeep(init, 0, init.length, "schm");
        if (schm != null && schm.body() + 8 <= schm.end()) {
            info.setScheme(new String(init, schm.body() + 4, 4, StandardCharsets.ISO_8859_1));
        }
        if (StringUtils.isBlank(info.getScheme())) {
            //schm 缺失时按 pattern 推断：0/0 是 cenc(AES-CTR)，非 0 是 cbcs(AES-CBC)
            info.setScheme(info.getCryptByteBlock() == 0 && info.getSkipByteBlock() == 0 ? "cenc" : "cbcs");
        }
        return info;
    }

    /**
     * 递归找任意深度的盒子（自动识别容器与音频/视频 sample entry 的固定头长）
     */
    static Box findDeep(byte[] data, int start, int end, String want) {
        for (Box box : boxes(data, start, end)) {
            if (want.equals(box.getType())) {
                return box;
            }
            int childStart = -1;
            if (CONTAINER_TYPES.contains(box.getType())) {
                childStart = box.body();
            } else if ("stsd".equals(box.getType())) {
                //stsd 前面是 version/flags(4) + entry_count(4)，之后才是 sample entry
                childStart = box.body() + 8;
            } else if ("enca".equals(box.getType()) || "mp4a".equals(box.getType())
                    || "encv".equals(box.getType()) || "mp4v".equals(box.getType())) {
                //AudioSampleEntry 固定 28 字节，VisualSampleEntry 固定 78 字节；两种都试，谁像盒子用谁
                int audio = box.body() + 28;
                int video = box.body() + 78;
                childStart = looksLikeBox(data, audio, box.end()) ? audio
                        : looksLikeBox(data, video, box.end()) ? video : -1;
            }
            if (childStart > 0 && childStart < box.end()) {
                Box found = findDeep(data, childStart, box.end(), want);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * 判断某位置看起来是不是一个合法盒子的开头（size 合理、type 是可见 ASCII）
     */
    private static boolean looksLikeBox(byte[] data, int off, int end) {
        if (off + 8 > end) {
            return false;
        }
        long size = readU32(data, off);
        if (size < 8 || off + size > end) {
            return false;
        }
        for (int i = 4; i < 8; i++) {
            int c = data[off + i] & 0xFF;
            if (c < 0x20 || c > 0x7E) {
                return false;
            }
        }
        return true;
    }

    /**
     * 解析一层盒子
     */
    static List<Box> boxes(byte[] data, int start, int end) {
        List<Box> list = new ArrayList<>();
        int p = start;
        while (p + 8 <= end) {
            long size = readU32(data, p);
            String type = new String(data, p + 4, 4, StandardCharsets.ISO_8859_1);
            int hdr = 8;
            if (size == 1) {
                if (p + 16 > end) {
                    break;
                }
                size = (readU32(data, p + 8) << 32) | readU32(data, p + 12);
                hdr = 16;
            } else if (size == 0) {
                size = end - p;
            }
            if (size < hdr || p + size > end) {
                break;
            }
            list.add(new Box(type, p, (int) size, hdr));
            p += (int) size;
        }
        return list;
    }

    private static long readU32(byte[] data, int p) {
        return ((long) (data[p] & 0xFF) << 24) | ((data[p + 1] & 0xFF) << 16)
                | ((data[p + 2] & 0xFF) << 8) | (data[p + 3] & 0xFF);
    }

    private static String hexOf(byte[] data, int from, int len) {
        StringBuilder hex = new StringBuilder(len * 2);
        for (int i = 0; i < len && from + i < data.length; i++) {
            hex.append(String.format("%02x", data[from + i]));
        }
        return hex.toString();
    }

    /**
     * 逐把密钥问 wrapper 换 contentKey
     * <p>一份清单里可能有多把：Apple enhancedHls 的典型结构是第一段用共享 prefetch 密钥、
     * 其余分片用每曲密钥。prefetch 那把只能拿 {@code adamId=0} 换，换到的还是模板；每曲密钥用真实 id。</p>
     */
    private static void resolveKeys(StreamPlan plan, String adamId) {
        Map<String, Integer> usage = keyUsage(plan);
        if (usage.isEmpty() && StringUtils.isNotBlank(plan.getKeyUri())) {
            //只有 EXT-X-KEY 没有分片级信息（异常清单），退回单密钥处理
            usage.put(plan.getKeyUri(), plan.getSegments().size());
        }
        if (usage.isEmpty()) {
            return;
        }
        String primary = primaryKeyUri(usage);
        AppleDownloadTrace.info("开始换取密钥：共 {} 把（{}），主密钥 uri={}", usage.size(),
                describeUsage(usage), shorten(primary));
        for (Map.Entry<String, Integer> entry : usage.entrySet()) {
            String keyUri = entry.getKey();
            KeyInfo info = new KeyInfo();
            info.setKeyUri(keyUri);
            info.setSegmentCount(entry.getValue());
            info.setPrefetch(WrapperLiteApiUtils.isPrefetchKey(keyUri));
            if (isInlineKey(keyUri)) {
                String base64 = inlineKeyBase64(keyUri);
                info.setContentKey(base64);
                info.setDecryptionKey(hexKey(base64));
                AppleDownloadTrace.info("密钥[inline]：覆盖 {} 片，来自清单内嵌 data:，{}",
                        entry.getValue(), AppleDownloadTrace.secret("contentKey", base64));
            } else {
                long keyStart = System.nanoTime();
                JSONObject payload = WrapperLiteApiUtils.keyPayload(adamId, keyUri);
                long keyCost = (System.nanoTime() - keyStart) / 1_000_000L;
                String contentKey = payload == null ? null : payload.getString("contentKey");
                info.setTemplateAvailable(payload != null && StringUtils.isNotBlank(payload.getString("ctx")));
                info.setContentKey(contentKey);
                info.setDecryptionKey(hexKey(contentKey));
                AppleDownloadTrace.info("密钥[wrapper]：覆盖 {} 片，uri={}，耗时 {}ms，payload 字段={}，{}，ctx 长度={}",
                        entry.getValue(), shorten(keyUri), keyCost,
                        payload == null ? "null（换取失败）" : payload.keySet(),
                        AppleDownloadTrace.secret("contentKey", contentKey),
                        payload == null ? 0 : StringUtils.defaultString(payload.getString("ctx")).length());
                if (payload == null) {
                    AppleDownloadTrace.error("密钥换取失败：wrapper /key 没返回数据（uri={}，adamId={}），"
                            + "排查 wrapper 登录态/订阅，或该 uri 是否属于别的账号", shorten(keyUri), adamId);
                }
            }
            plan.getKeys().add(info);
        }
        KeyInfo main = null;
        for (KeyInfo info : plan.getKeys()) {
            if (info.getKeyUri().equals(primary)) {
                main = info;
                break;
            }
        }
        if (main == null) {
            main = plan.getKeys().get(0);
        }
        plan.setContentKey(main.getContentKey());
        plan.setDecryptionKey(main.getDecryptionKey());
        plan.setKeyPrefetch(main.isPrefetch());
        plan.setKeyTemplateAvailable(main.isTemplateAvailable());
        AppleDownloadTrace.info("主密钥确定：覆盖 {} 片，prefetch={}，模板可用={}，{}，{}",
                main.getSegmentCount(), main.isPrefetch(), main.isTemplateAvailable(),
                AppleDownloadTrace.secret("contentKey", main.getContentKey()),
                AppleDownloadTrace.secret("decryptionKey", main.getDecryptionKey()));

        if (plan.getKeys().size() > 1) {
            StringBuilder detail = new StringBuilder();
            for (KeyInfo info : plan.getKeys()) {
                detail.append(info.getSegmentCount()).append(" 片用 ")
                        .append(info.isPrefetch() ? "prefetch 密钥" : shorten(info.getKeyUri()))
                        .append(info.getDecryptionKey() == null ? "（没换到）" : "（已换到）").append("；");
            }
            plan.getNotes().add("这份清单中途换了 " + plan.getKeys().size() + " 把密钥：" + detail
                    + "主密钥是覆盖 " + main.getSegmentCount() + " 片的那把。ffmpeg -decryption_key 只能给一把，"
                    + "所以用主密钥解出来的文件，开头那 " + prefetchSegments(plan) + " 段（prefetch 密钥覆盖的部分）会是噪声；"
                    + "要完整就得按分片分别解（mp4decrypt / 模板解密）");
        }
        if (main.getDecryptionKey() == null) {
            plan.getNotes().add(main.isTemplateAvailable()
                    ? "主密钥只换到 ctx/state 上下文模板、没有 contentKey：这条流是 SAMPLE-AES(cbcs)，"
                    + "得按模板解（amdl 那套），16 字节 hex 解不了"
                    : "主密钥没换到 contentKey，检查 wrapper 登录态（日志里会有 key retrieval failed）");
        } else if (main.getDecryptionKey().length() != 32) {
            //AES-128 只认 16 字节；长度不对说明 wrapper 给的东西不是裸密钥（ctx 模板、key+iv 拼接、多把 key 拼一起）
            plan.getNotes().add("⚠ 主密钥是 " + main.getDecryptionKey().length() + " 位 hex（"
                    + shorten(main.getDecryptionKey()) + "），不是 16 字节："
                    + "AES-128 只接受 32 位 hex，先用 /verify 看具体判定，别直接丢给 ffmpeg/mp4decrypt");
        }
    }

    /**
     * prefetch 密钥覆盖了多少个分片（用于提示开头多少内容会用错密钥）
     */
    private static int prefetchSegments(StreamPlan plan) {
        for (KeyInfo info : plan.getKeys()) {
            if (info.isPrefetch() && info.getSegmentCount() < plan.getSegments().size()) {
                return info.getSegmentCount();
            }
        }
        return 0;
    }

    /**
     * 把「密钥 URI → 覆盖分片数」拼成一行，便于核对密钥分布
     *
     * @param usage 密钥使用统计
     * @return 形如 {@code .../c6→19 片；.../s1/e1→1 片}
     */
    private static String describeUsage(Map<String, Integer> usage) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> entry : usage.entrySet()) {
            if (sb.length() > 0) {
                sb.append("；");
            }
            sb.append(shorten(entry.getKey())).append("→").append(entry.getValue()).append(" 片");
        }
        return sb.toString();
    }

    private static String shorten(String uri) {
        if (uri == null || uri.length() <= 60) {
            return uri;
        }
        return uri.substring(0, 60) + "...";
    }

    /**
     * 判断 wrapper /m3u8 返回的 m3u8 字段是不是清单地址（而不是清单文本）
     */
    static boolean isPlaylistUrl(String value) {
        if (StringUtils.isBlank(value)) {
            return false;
        }
        String trimmed = value.trim();
        //清单文本一定多行（至少 #EXTM3U 加一行 URI），先排除，避免把文本里的某一行当地址
        if (trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0) {
            return false;
        }
        if (!trimmed.toLowerCase(Locale.ROOT).startsWith("http")) {
            return false;
        }
        //清单 URL 都以 .m3u8 结尾（可能带查询串）
        String path = trimmed;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        return path.toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }

    /**
     * 密钥是不是内嵌在清单里（{@code URI="data:;base64,xxx"}）
     * <p>wrapper 的 /webplayback 清单就是这么给的，这种密钥不用问 wrapper /key，本地 base64 解出来就是
     * contentKey。{@code /stream/key} 和 {@link #resolve} 共用这个判断，避免两边行为不一致。</p>
     *
     * @param keyUri EXT-X-KEY 的 URI
     * @return 是内嵌密钥返回 true
     */
    public static boolean isInlineKey(String keyUri) {
        return StringUtils.isNotBlank(keyUri) && keyUri.trim().toLowerCase(Locale.ROOT).startsWith("data:");
    }

    /**
     * 取出内嵌密钥的 base64 正文（{@code data:;base64,AAAA...} → {@code AAAA...}）
     *
     * @param keyUri EXT-X-KEY 的 URI
     * @return base64 文本；不是内嵌密钥或格式不对时返回 null
     */
    public static String inlineKeyBase64(String keyUri) {
        if (!isInlineKey(keyUri)) {
            return null;
        }
        int comma = keyUri.indexOf(',');
        if (comma < 0 || comma == keyUri.length() - 1) {
            return null;
        }
        String base64 = keyUri.substring(comma + 1).trim();
        return StringUtils.isBlank(base64) ? null : base64;
    }

    /**
     * 解析主清单：变体（EXT-X-STREAM-INF）+ 音频组（EXT-X-MEDIA TYPE=AUDIO）
     */
    static void parseMaster(StreamPlan plan, String text) {
        Map<String, String> pendingStream = null;
        for (String raw : text.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                pendingStream = attrs(line);
                continue;
            }
            if (line.startsWith("#EXT-X-MEDIA:")) {
                //TYPE=AUDIO 不带引号，属性正则抠不到，直接判文本
                if (line.toUpperCase(Locale.ROOT).contains("TYPE=AUDIO")) {
                    Map<String, String> attrs = attrs(line);
                    AudioGroup group = new AudioGroup();
                    group.setGroupId(attrs.get("GROUP-ID"));
                    group.setName(attrs.get("NAME"));
                    group.setUri(attrs.get("URI"));
                    plan.getAudioGroups().add(group);
                }
                continue;
            }
            if (line.startsWith("#")) {
                continue;
            }
            if (pendingStream != null) {
                Variant variant = new Variant();
                variant.setAudio(pendingStream.get("AUDIO"));
                variant.setCodecs(pendingStream.get("CODECS"));
                variant.setBandwidth(parseLong(pendingStream.get("BANDWIDTH"), 0));
                variant.setUri(line);
                plan.getVariants().add(variant);
                pendingStream = null;
            }
        }
    }

    /**
     * 解析媒体清单：init 段、密钥（可能中途切换）、分片（支持 EXT-X-BYTERANGE 的省略偏移写法）
     * <p><b>关键：一份清单里可能有多把密钥。</b>Apple 的 enhancedHls 就是这种结构：第一个 EXT-X-KEY 是
     * 共享 prefetch 密钥（{@code skd://.../P000000000/s1/e1}），从第二个分片起切换成这首歌自己的
     * {@code skd://itunes.apple.com/p{songId}/c6}。只取第一条会永远拿不到真正的密钥。</p>
     */
    static void parseMedia(StreamPlan plan, String text, String baseUrl) {
        long pendingLength = -1;
        long pendingOffset = -1;
        long lastEnd = 0;
        //当前生效的密钥，EXT-X-KEY 出现一次就换一次，作用到后面的分片
        String currentKey = null;
        for (String raw : text.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("#EXT-X-MAP:")) {
                Map<String, String> attrs = attrs(line);
                plan.setInitUrl(absolute(attrs.get("URI"), baseUrl));
                String range = attrs.get("BYTERANGE");
                if (StringUtils.isNotBlank(range)) {
                    String[] parts = range.split("@");
                    plan.setInitLength(parseLong(parts[0], -1));
                    plan.setInitOffset(parts.length > 1 ? parseLong(parts[1], 0) : 0);
                }
                continue;
            }
            if (line.startsWith("#EXT-X-KEY:")) {
                Matcher methodMatcher = METHOD_PATTERN.matcher(line);
                String method = methodMatcher.find() ? methodMatcher.group(1).trim() : null;
                if (method == null || "NONE".equalsIgnoreCase(method)) {
                    currentKey = null;
                    continue;
                }
                currentKey = attrs(line).get("URI");
                if (StringUtils.isBlank(plan.getKeyUri())) {
                    //第一条只是兜底展示用，真正解密要看每个分片的 keyUri
                    plan.setKeyUri(currentKey);
                    plan.setKeyMethod(method);
                } else if (!java.util.Objects.equals(plan.getKeyUri(), currentKey)) {
                    plan.setKeyMulti(true);
                }
                continue;
            }
            if (line.startsWith("#EXT-X-BYTERANGE:")) {
                String range = line.substring(line.indexOf(':') + 1).trim();
                String[] parts = range.split("@");
                pendingLength = parseLong(parts[0], -1);
                pendingOffset = parts.length > 1 ? parseLong(parts[1], 0) : lastEnd;
                continue;
            }
            if (line.startsWith("#")) {
                continue;
            }
            Segment segment = new Segment();
            segment.setUrl(absolute(line, baseUrl));
            segment.setKeyUri(currentKey);
            if (pendingLength > 0) {
                segment.setLength(pendingLength);
                segment.setOffset(pendingOffset);
                lastEnd = pendingOffset + pendingLength;
            } else {
                segment.setLength(-1);
                segment.setOffset(0);
                lastEnd = 0;
            }
            plan.getSegments().add(segment);
            pendingLength = -1;
            pendingOffset = -1;
        }
    }

    /**
     * 统计每个密钥覆盖了多少分片，按首次出现顺序
     * <p>数量最多的那把就是「主密钥」，解密整个文件以它为准。</p>
     *
     * @param plan 已解析的计划
     * @return keyUri → 分片数
     */
    static Map<String, Integer> keyUsage(StreamPlan plan) {
        Map<String, Integer> usage = new LinkedHashMap<>();
        for (Segment segment : plan.getSegments()) {
            if (StringUtils.isNotBlank(segment.getKeyUri())) {
                usage.merge(segment.getKeyUri(), 1, Integer::sum);
            }
        }
        return usage;
    }

    /**
     * 主密钥：覆盖分片最多的那把；一样多时取后出现的（Apple 的 prefetch 密钥只盖第一段，
     * 真正的每曲密钥在后面生效）
     */
    static String primaryKeyUri(Map<String, Integer> usage) {
        String primary = null;
        int best = -1;
        for (Map.Entry<String, Integer> entry : usage.entrySet()) {
            if (entry.getValue() >= best) {
                best = entry.getValue();
                primary = entry.getKey();
            }
        }
        return primary;
    }

    /**
     * 变体的编码器写法：AUDIO 是已知编码器名（alac/aac/atmos…）就直接用，
     * 否则从 CODECS 里翻一个已知的（mp4a.40.2 → aac），文件名/日志用这个比 "aud-alac" 清楚
     */
    static String codecOf(Variant variant) {
        if (variant == null) {
            return null;
        }
        String audio = variant.getAudio();
        if (StringUtils.isNotBlank(audio) && CODEC_ALIAS.containsKey(audio.trim().toLowerCase(Locale.ROOT))) {
            return audio.trim().toLowerCase(Locale.ROOT);
        }
        String codecs = variant.getCodecs();
        if (StringUtils.isNotBlank(codecs)) {
            for (String token : codecs.split(",")) {
                String known = codecNameOf(token);
                if (known != null) {
                    return known;
                }
            }
        }
        return StringUtils.isNotBlank(audio) ? audio : codecs;
    }

    /**
     * CODECS 里的一个 token 映射成已知编码器名，不认识返回 null
     */
    private static String codecNameOf(String token) {
        String value = token.trim().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, List<String>> entry : CODEC_ALIAS.entrySet()) {
            if (entry.getKey().equals(value) || entry.getValue().contains(value)) {
                return entry.getKey();
            }
        }
        return null;
    }

    /**
     * 按目标音质挑变体：打分制，避免 "aac" 误命中 "aac-he"
     * <p>alac 两档（无损 / 高解析）在清单里同名，编码器打分一样，再用 BANDWIDTH 做一次倾向：
     * 要高解析就偏向带宽大的那条，要无损就偏向小的那条。清单里通常只有一条 alac，
     * 这时无论要哪档都选它，再在 notes 里说明实际情况。</p>
     */
    static Variant chooseVariant(StreamPlan plan, String qualityValue) {
        List<Variant> variants = plan.getVariants();
        if (StringUtils.isBlank(qualityValue)) {
            plan.getNotes().add("没指定 quality，用清单里的第一条变体（编码器 " + codecOf(variants.get(0)) + "）");
            return variants.get(0);
        }
        String target = qualityValue.trim().toLowerCase(Locale.ROOT);
        boolean hiresRequested = "alac-hires".equals(target);
        boolean losslessRequested = "alac".equals(target);
        Variant best = null;
        int bestScore = 0;
        for (Variant variant : variants) {
            //AUDIO 可能是 "alac" 这种编码器名，也可能是 "aud-alac" 这种组名，所以 CODECS 一起打分兜底
            int base = Math.max(score(codecOf(variant), qualityValue), score(variant.getCodecs(), qualityValue));
            if (base <= 0) {
                continue;
            }
            if (hiresRequested || losslessRequested) {
                boolean alac = "alac".equals(codecOf(variant));
                if (alac) {
                    boolean hires = variant.getBandwidth() >= HIRES_BANDWIDTH;
                    if (hiresRequested) {
                        base += hires ? 20 : -20;
                    } else {
                        base += hires ? -20 : 20;
                    }
                }
            }
            if (best == null || base > bestScore) {
                bestScore = base;
                best = variant;
            }
        }
        if (best == null) {
            plan.getNotes().add("清单里没有 " + qualityValue + " 这一档，回落第一条变体（编码器 "
                    + codecOf(variants.get(0)) + "）；可用的见 variants");
            return variants.get(0);
        }
        return best;
    }

    /**
     * 编码器文本与目标音质的匹配分：完全相等 > 逗号分段相等 > 包含
     */
    static int score(String codecText, String qualityValue) {
        if (StringUtils.isBlank(codecText)) {
            return 0;
        }
        String text = codecText.toLowerCase(Locale.ROOT);
        String target = qualityValue.trim().toLowerCase(Locale.ROOT);
        int best = 0;
        for (String token : CODEC_ALIAS.getOrDefault(target, List.of(target))) {
            if (text.equals(token)) {
                return 100;
            }
            for (String part : text.split(",")) {
                if (part.trim().equals(token)) {
                    return 90;
                }
            }
            if (text.contains(token)) {
                best = Math.max(best, 50);
            }
        }
        return best;
    }

    /**
     * 选中变体对应的音频流清单地址：优先 EXT-X-MEDIA 里同 GROUP-ID 的 URI（那是真正的音频流）
     */
    static String playlistUrlOf(StreamPlan plan, Variant variant) {
        String audio = variant.getAudio();
        if (StringUtils.isNotBlank(audio)) {
            for (AudioGroup group : plan.getAudioGroups()) {
                if (audio.equalsIgnoreCase(group.getGroupId()) && StringUtils.isNotBlank(group.getUri())) {
                    return group.getUri();
                }
            }
        }
        return variant.getUri();
    }

    /**
     * 估算总字节数：只有 all 分片都带 BYTERANGE 才算得准，否则返回 -1
     */
    static long estimateBytes(StreamPlan plan) {
        long total = StringUtils.isNotBlank(plan.getInitUrl()) && plan.getInitLength() > 0 ? plan.getInitLength() : 0;
        for (Segment segment : plan.getSegments()) {
            if (segment.getLength() <= 0) {
                return -1;
            }
            total += segment.getLength();
        }
        return total;
    }

    // ================================================================ 下载 / 解密

    /**
     * 把 init + 分片按顺序写进输出流（就是完整的加密 m4a）
     *
     * @param plan 解析结果
     * @param out  输出流，调用方负责关闭
     * @return 实际写入字节数
     */
    public static long writeEncrypted(StreamPlan plan, OutputStream out) throws IOException {
        long total = 0;
        if (StringUtils.isNotBlank(plan.getInitUrl())) {
            total += copyTo(plan.getInitUrl(), plan.getInitOffset(), plan.getInitLength(), out);
        }
        int index = 0;
        for (Segment segment : plan.getSegments()) {
            total += copyTo(segment.getUrl(), segment.getOffset(), segment.getLength(), out);
            index++;
            if (index % 20 == 0) {
                log.info("apple 流下载中 {}/{} 分片，累计 {} 字节", index, plan.getSegments().size(), total);
            }
        }
        log.info("apple 流下载完成：{} 个分片，{} 字节", plan.getSegments().size(), total);
        return total;
    }

    /**
     * 下到临时目录的加密文件
     *
     * @param plan 解析结果
     * @return 临时文件（调用方负责删除）
     */
    public static File writeEncryptedToTemp(StreamPlan plan) throws IOException {
        File temp = File.createTempFile("apple_stream_" + plan.getAdamId() + "_", ".m4a", DownloadUtils.getProgramTempDir());
        boolean written = false;
        try (OutputStream out = Files.newOutputStream(temp.toPath())) {
            writeEncrypted(plan, out);
            written = true;
        } finally {
            //写一半失败也要删：这是未解密的加密流，留着既没用又占空间
            if (!written) {
                SafeFileUtil.safeDelete(temp);
            }
        }
        return temp;
    }

    /**
     * 用 ffmpeg 解密（FairPlay 走的是标准 CENC，{@code -decryption_key} 就能解）
     *
     * @param encrypted 加密文件
     * @param keyHex    32 位 hex 密钥
     * @param output    明文输出文件
     * @return 明文文件
     */
    public static File decrypt(File encrypted, String keyHex, File output) throws IOException {
        if (StringUtils.isBlank(keyHex)) {
            throw new IOException("没有解密密钥，无法解密");
        }
        String ffmpeg = ffmpegPath();
        if (ffmpeg == null) {
            throw new IOException("找不到 ffmpeg：JavaCV 内置的可执行文件没解出来，也没配 PATH；"
                    + "本地可以先手动跑 ffmpeg -decryption_key " + keyHex + " -i enc.m4a -c copy out.m4a");
        }
        if (output.exists() && !output.delete()) {
            throw new IOException("旧输出文件删不掉：" + output.getAbsolutePath());
        }
        List<String> command = List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
                "-decryption_key", keyHex, "-i", encrypted.getAbsolutePath(), "-c", "copy", output.getAbsolutePath());
        log.info("apple 解密：{}", String.join(" ", command));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String logText;
        try (InputStream input = process.getInputStream()) {
            logText = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        try {
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IOException("ffmpeg 解密超时被终止");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("ffmpeg 解密被中断", e);
        }
        if (process.exitValue() != 0 || !output.isFile() || output.length() == 0) {
            throw new IOException("ffmpeg 解密失败，退出码 " + process.exitValue() + "，输出：" + head(logText));
        }
        log.info("apple 解密完成：{}，{} 字节", output.getAbsolutePath(), output.length());
        return output;
    }

    /**
     * 取 JavaCV 自带的 ffmpeg 可执行文件路径（容器里没有 PATH 版 ffmpeg 也能跑）
     *
     * @return 可执行文件路径；失败返回 null
     */
    public static String ffmpegPath() {
        // 统一走 FfmpegLocator：JavaCV 在 fat jar 下无法提取 .so，
        // 需回退到 JAVE 内置 ffmpeg（classpath 解压，不依赖 java.library.path）。
        return com.sqmusicplus.v3.utils.FfmpegLocator.ffmpegPath();
    }

    // ================================================================ 工具

    /**
     * contentKey（base64 的 16 字节）转 ffmpeg 要的 32 位 hex
     *
     * @param contentKey wrapper /key 返回值
     * @return 32 位小写 hex；已经是 hex 就原样返回
     */
    public static String hexKey(String contentKey) {
        if (StringUtils.isBlank(contentKey)) {
            return null;
        }
        String trimmed = contentKey.trim();
        if (trimmed.matches("(?i)[0-9a-f]{32}")) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(trimmed);
        } catch (Exception e) {
            try {
                raw = Base64.getUrlDecoder().decode(trimmed);
            } catch (Exception ignored) {
                return null;
            }
        }
        StringBuilder hex = new StringBuilder(raw.length * 2);
        for (byte b : raw) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    /**
     * 拉文本（m3u8 / 分片之外的场景），先裸请求，失败再带 token 头重试
     *
     * @param url 地址
     * @return 文本；失败返回 null
     */
    public static String fetchText(String url) {
        byte[] bytes = fetchBytes(url, 0, -1, false);
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * 拉一段字节，成功返回数据，失败返回 null
     */
    /**
     * 按字节区间拉一段数据（给密钥自检用：只要分片头部的 moof + 一小段 mdat）
     *
     * @param url    完整地址
     * @param offset 起点
     * @param length 长度
     * @return 字节；失败返回 null
     */
    public static byte[] fetchRange(String url, long offset, long length) {
        return fetchBytes(url, offset, length, false);
    }

    private static byte[] fetchBytes(String url, long offset, long length, boolean withAuth) {
        Request request;
        try {
            Request.Builder builder = new Request.Builder().url(url).get();
            if (length > 0) {
                builder.header("Range", "bytes=" + offset + "-" + (offset + length - 1));
            }
            if (withAuth) {
                builder.header("authorization", "Bearer " + StringUtils.defaultString(
                                SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_TOKEN)))
                        .header("Media-User-Token", StringUtils.defaultString(
                                SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_MEDIAUSERTOKEN)))
                        .header("origin", StringUtils.defaultString(
                                SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_ORIGIN)))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0");
            }
            request = builder.build();
        } catch (IllegalArgumentException e) {
            //相对路径/非法 URL 到这一层就别再抛运行时异常了，给调用方一个能看懂的信息
            if (!withAuth) {
                return fetchBytes(url, offset, length, true);
            }
            log.warn("apple 地址不是合法 URL：{}", url);
            return null;
        }
        AppleDownloadTrace.debug("拉取分片：range={}-{}，带认证={}，url={}", offset,
                length > 0 ? (offset + length - 1) : -1, withAuth, url);
        long start = System.nanoTime();
        try (Response response = HTTP_CLIENT.newCall(request).execute()) {
            int code = response.code();
            long cost = (System.nanoTime() - start) / 1_000_000L;
            if (code != 200 && code != 206) {
                if (!withAuth) {
                    AppleDownloadTrace.debug("拉取返回 {}，改用带认证的请求重试一次：{}", code, url);
                    return fetchBytes(url, offset, length, true);
                }
                AppleDownloadTrace.warn("拉取失败：httpCode={}，耗时 {}ms，range={}-{}，url={}",
                        code, cost, offset, length > 0 ? (offset + length - 1) : -1, url);
                return null;
            }
            ResponseBody body = response.body();
            byte[] bytes = body == null ? new byte[0] : body.bytes();
            AppleDownloadTrace.debug("拉取完成：httpCode={}，{} 字节，耗时 {}ms，url={}",
                    code, bytes.length, cost, url);
            return bytes;
        } catch (Exception e) {
            long cost = (System.nanoTime() - start) / 1_000_000L;
            if (!withAuth) {
                AppleDownloadTrace.debug("拉取异常（{}ms）：{}，改用带认证的请求重试一次", cost, e.toString());
                return fetchBytes(url, offset, length, true);
            }
            AppleDownloadTrace.warn("拉取异常（{}ms）：{}，url={}", cost, e.toString(), url, e);
            return null;
        }
    }

    /**
     * 边下边写，避免整段音频读进内存
     */
    private static long copyTo(String url, long offset, long length, OutputStream out) throws IOException {
        Request request;
        try {
            Request.Builder builder = new Request.Builder().url(url).get();
            if (length > 0) {
                builder.header("Range", "bytes=" + offset + "-" + (offset + length - 1));
            }
            request = builder.build();
        } catch (IllegalArgumentException e) {
            //正常流程 resolve 已经把相对路径拦下了，这里是最后的兜底，给出可读错误而不是 500
            throw new IOException("分片地址不是合法 URL（多半是相对路径没解析出基准）：" + url, e);
        }
        try (Response response = HTTP_CLIENT.newCall(request).execute()) {
            int code = response.code();
            if (code != 200 && code != 206) {
                throw new IOException("分片下载失败 httpCode=" + code + "，url=" + url);
            }
            ResponseBody body = response.body();
            if (body == null) {
                return 0;
            }
            return body.byteStream().transferTo(out);
        }
    }

    /**
     * 取标签属性
     */
    private static Map<String, String> attrs(String line) {
        Map<String, String> map = new LinkedHashMap<>();
        Matcher matcher = ATTR_PATTERN.matcher(line);
        while (matcher.find()) {
            map.put(matcher.group(1).toUpperCase(Locale.ROOT), matcher.group(2));
        }
        //BANDWIDTH / TYPE / METHOD 这类是裸值（不带引号），上面那条正则抠不到
        Matcher bare = ATTR_BARE_PATTERN.matcher(line);
        while (bare.find()) {
            map.putIfAbsent(bare.group(1).toUpperCase(Locale.ROOT), bare.group(2).trim());
        }
        return map;
    }

    /**
     * 相对地址按基准补全，补不了就返回原值
     */
    private static String absolute(String url, String baseUrl) {
        if (StringUtils.isBlank(url)) {
            return url;
        }
        if (isAbsolute(url) || StringUtils.isBlank(baseUrl)) {
            return url;
        }
        try {
            return URI.create(baseUrl).resolve(url).toString();
        } catch (Exception e) {
            return url;
        }
    }

    private static boolean isAbsolute(String url) {
        return StringUtils.isNotBlank(url) && url.toLowerCase(Locale.ROOT).startsWith("http");
    }

    private static long parseLong(String value, long defaultValue) {
        if (StringUtils.isBlank(value)) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static String head(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 300 ? text : text.substring(0, 300) + "...";
    }

    // ================================================================ 数据结构

    /**
     * 一个 mp4 盒子（只留排查需要的位置/长度信息）
     */
    @Getter
    @Setter
    public static class Box {
        private String type;
        private int offset;
        private int size;
        /**
         * 盒子头长度，8 或 16（largesize）
         */
        private int headerSize;

        public Box(String type, int offset, int size, int headerSize) {
            this.type = type;
            this.offset = offset;
            this.size = size;
            this.headerSize = headerSize;
        }

        /**
         * 盒子结束位置（不含）
         */
        public int end() {
            return offset + size;
        }

        /**
         * 盒子内容起点
         */
        public int body() {
            return offset + headerSize;
        }
    }

    /**
     * 加密头信息（来自 init 段的 {@code tenc}/{@code schm} 与首个分片的 {@code saiz}/{@code senc}）
     * <p>{@code kid} 是密钥编号，<b>不是</b>解密密钥：两者相同就说明上游给的是占位值。</p>
     */
    @Getter
    @Setter
    public static class EncryptionInfo {
        /**
         * tenc.default_KID，32 位 hex
         */
        private String kid;
        /**
         * 每个样本的 IV 字节数（Apple 常见 8）
         */
        private int perSampleIvSize;
        /**
         * 加密方案：cenc（AES-CTR）或 cbcs（AES-CBC + pattern 加密）
         */
        private String scheme;
        /**
         * cbcs 用：constant IV 的长度（per_sample_IV_size 为 0 时由它提供 IV）
         */
        private int constantIvSize;
        /**
         * cbcs 用：constant IV 的 hex，每个样本都从这个 IV 起算
         */
        private String constantIv;
        private int cryptByteBlock;
        private int skipByteBlock;
        /**
         * 样本是否被标记为受保护
         */
        private boolean protectedSample;
        /**
         * saiz 的 default_sample_info_size：每样本的加密信息字节数（IV + subsample 信息）
         */
        private int sampleInfoSize;
        /**
         * 首个分片的样本数
         */
        private int sampleCount;
        /**
         * 首样本明文部分字节数（>0 表示 subsample 部分加密）
         */
        private int firstSampleClear;
        /**
         * 首样本被加密部分字节数
         */
        private int firstSampleEncrypted;
    }

    /**
     * 主清单里的一个变体（一种音质）
     */
    @Getter
    @Setter
    public static class Variant {
        /**
         * EXT-X-STREAM-INF 的 AUDIO 属性（Apple Music 里通常就是 alac/aac/atmos 这种编码器名）
         */
        private String audio;
        /**
         * EXT-X-STREAM-INF 的 CODECS 属性（兜底）
         */
        private String codecs;
        /**
         * 码率
         */
        private long bandwidth;
        /**
         * 变体指向的清单地址（可能是音频流清单，真实音频流优先看 EXT-X-MEDIA）
         */
        private String uri;
    }

    /**
     * 主清单里的音频组（EXT-X-MEDIA TYPE=AUDIO），真正可下的音频流在这里
     */
    @Getter
    @Setter
    public static class AudioGroup {
        private String groupId;
        private String name;
        private String uri;
    }

    /**
     * 一个分片
     */
    @Getter
    @Setter
    public static class Segment {
        private String url;
        /**
         * 该分片生效的密钥 URI（清单里 EXT-X-KEY 可能中途切换），未加密为 null
         */
        private String keyUri;
        /**
         * Range 起点，没有 BYTERANGE 时为 0
         */
        private long offset;
        /**
         * Range 长度，没有 BYTERANGE 时为 -1（整段拉）
         */
        private long length;
    }

    /**
     * 一把密钥的解析结果
     */
    @Getter
    @Setter
    public static class KeyInfo {
        /**
         * EXT-X-KEY 的 URI
         */
        private String keyUri;
        /**
         * 覆盖的分片数
         */
        private int segmentCount;
        /**
         * wrapper 换到的 contentKey（base64）
         */
        private String contentKey;
        /**
         * 32 位 hex，直接给 ffmpeg -decryption_key
         */
        private String decryptionKey;
        /**
         * 是不是 Apple 共享 prefetch 密钥（adamId=0 换）
         */
        private boolean prefetch;
        /**
         * wrapper 是否返回了 ctx/state 上下文模板（有就说明只能按模板解）
         */
        private boolean templateAvailable;
    }

    /**
     * 下载 + 解密计划，也是 /stream/plan 返回的结构
     */
    @Getter
    @Setter
    public static class StreamPlan {
        private String adamId;
        /**
         * 请求的音质（PlugBrType 的 value）
         */
        private String requestedQuality;
        /**
         * 实际选中的编码器
         */
        private String codec;
        /**
         * alac 流的位深（init 的 alac magic cookie 读到才有）
         */
        private Integer alacBitDepth;
        /**
         * alac 流的采样率（init 的 alac magic cookie 读到才有）
         * <p>&gt;48000 即高解析无损（24bit/96kHz、192kHz），否则是普通无损（≤24bit/48kHz）。</p>
         */
        private Integer alacSampleRate;
        /**
         * 播放列表来源：/m3u8 或 /webplayback
         */
        private String playlistSource;
        /**
         * wrapper 返回的清单原文（可能是主清单，也可能是媒体清单）
         */
        private String masterM3u8;
        /**
         * 主清单里的变体
         */
        private List<Variant> variants = new ArrayList<>();
        /**
         * 主清单里的音频组
         */
        private List<AudioGroup> audioGroups = new ArrayList<>();
        /**
         * 选中音频流的清单地址（wrapper 直出媒体清单时为空）
         */
        private String playlistUrl;
        /**
         * 媒体清单原文（分片信息就来自这里）
         */
        private String playlistM3u8;
        /**
         * init 段地址（EXT-X-MAP）
         */
        private String initUrl;
        private long initOffset;
        private long initLength = -1;
        /**
         * 加密方式，SAMPLE-AES / NONE 等
         */
        private String keyMethod;
        /**
         * 密钥引用 skd://xxxx（清单里第一条）
         */
        private String keyUri;
        /**
         * 清单里是否中途换过密钥（Apple enhancedHls 常见：首段 prefetch 密钥 + 其余每曲密钥）
         */
        private boolean keyMulti;
        /**
         * 每把密钥的解析结果，按首次出现顺序；量最大的那把是主密钥
         */
        private List<KeyInfo> keys = new ArrayList<>();
        /**
         * 是否 Apple 共享 prefetch 密钥（skd://itunes.apple.com/P000000000/s1/e1），
         * 这种只能拿 adamId=0 去换，而且换到的是模板不是每首歌的密钥
         */
        private boolean keyPrefetch;
        /**
         * wrapper /key 有没有返回 ctx/state 上下文模板（有就说明这条流是 cbcs，得按模板解）
         */
        private boolean keyTemplateAvailable;
        /**
         * wrapper /key 返回的 contentKey（base64）
         */
        private String contentKey;
        /**
         * 转好的 32 位 hex 密钥，直接给 ffmpeg -decryption_key
         */
        private String decryptionKey;
        /**
         * 加密头信息（init 段的 tenc/schm + 首个分片的 saiz），拿不到时为 null
         */
        private EncryptionInfo encryption;
        /**
         * 解出来的「密钥」是否等于 tenc 里的 KID
         * <p>为 true 表示上游给的是密钥编号而不是内容密钥，用它解密只能得到噪声。</p>
         * <p>注意：只有 {@link #encryptionChecked} 为 true 时这个值才可信——init 段没拉到、
         * 或者清单里没有 tenc 时不做判断，false 只代表「没发现问题是 KID」。</p>
         */
        private boolean keyIsKid;
        /**
         * 是否真的做过加密头自检（拉到了 init 段并解析出 tenc）
         * <p>false 时 {@link #keyIsKid} 没有意义，不能当作「密钥没问题」的证据。</p>
         */
        private boolean encryptionChecked;
        /**
         * 分片
         */
        private List<Segment> segments = new ArrayList<>();
        /**
         * 拼装后大小，算不出来为 -1
         */
        private long totalBytes = -1;
        /**
         * 排查信息
         */
        private List<String> notes = new ArrayList<>();
    }
}
