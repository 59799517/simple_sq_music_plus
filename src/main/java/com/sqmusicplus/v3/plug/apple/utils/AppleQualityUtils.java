package com.sqmusicplus.v3.plug.apple.utils;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.plug.entity.Music;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @Classname AppleQualityUtils
 * @Description apple 歌曲支持音质解析
 * <p>
 * <b>首选 Apple 接口给的单曲音质清单</b>：{@code attributes.audioVariants}
 * （{@code dolby-atmos / dolby-audio / hi-res-lossless / lossless / lossy-stereo}），
 * 没有就退到 {@code attributes.audioTraits}（值域基本一致，但不列 AAC 三档，按「都有」补齐），
 * 一个档位映射成一个 {@link PlugBrType}，不用猜、也不用发额外请求。
 * </p>
 * <p>
 * 两个字段都没有时才回落到解析 m3u8：wrapper-lite {@code GET /m3u8?adamId=} 返回未解密的播放列表
 * （拿不到再用 {@code /webplayback}），解析 {@code #EXT-X-STREAM-INF} 上的 {@code AUDIO} / {@code CODECS}
 * 得到编码器（alac、aac、aac-he、atmos、ac3 …）。alac 两档同名，先按 {@code BANDWIDTH} 粗分，
 * 有清单地址时再读 init 里的 alac 参数定准。
 * </p>
 *
 * @Version 1.0.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Slf4j
public final class AppleQualityUtils {

    /**
     * 歌曲属性里增强 HLS 播放列表的节点名
     */
    private static final String ENHANCED_HLS = "enhancedHls";

    /**
     * 歌曲属性里 Apple 官方的音质清单节点名
     */
    private static final String AUDIO_VARIANTS = "audioVariants";

    /**
     * 歌曲属性里的音质标记节点名（搜索/专辑曲目节点常见，值域和 audioVariants 基本一致）
     */
    private static final String AUDIO_TRAITS = "audioTraits";

    /**
     * alac 变体按带宽粗分无损/高解析的阈值（EXT-X-STREAM-INF 的 BANDWIDTH，单位 bit/s）
     * <p>无损最高 24bit/48kHz，实测码率 1~2.5Mbps；高解析是 24bit/96kHz 以上，一般 4Mbps 起。</p>
     */
    private static final long HIRES_BANDWIDTH = 3_000_000L;

    /**
     * 音质解析并发数，一页搜索结果最多 25 首，8 路足够
     */
    private static final int MAX_PARALLEL = 8;

    /**
     * 单首歌音质解析的超时时间
     */
    private static final long TASK_TIMEOUT_SECONDS = 30;

    /**
     * 播放列表缓存上限，超过就整体清空，避免长跑服务内存膨胀
     */
    private static final int CACHE_LIMIT = 2000;

    private static final Pattern AUDIO_PATTERN = Pattern.compile("AUDIO=\"([^\"]*)\"");

    private static final Pattern CODECS_PATTERN = Pattern.compile("CODECS=\"([^\"]*)\"");

    private static final Pattern BANDWIDTH_PATTERN = Pattern.compile("BANDWIDTH=(\\d+)");

    /**
     * 直连 Apple CDN 拉播放列表用的客户端
     * <p>{@code retryOnConnectionFailure} 保持开启：CDN 的 keep-alive 连接会先于 OkHttp 连接池过期，
     * 复用那一刻会 EOF，OkHttp 自己重发一次即可，关掉就变成解析失败。</p>
     */
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .connectionPool(new ConnectionPool(4, 30, TimeUnit.SECONDS))
            .build();

    private static final ExecutorService POOL = Executors.newFixedThreadPool(MAX_PARALLEL, runnable -> {
        Thread thread = new Thread(runnable, "apple-quality");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * 歌曲 id（adamId）-> 支持音质，同一首歌在会话里只解析一次
     */
    private static final Map<String, List<PlugBrType>> CACHE = new ConcurrentHashMap<>();

    private AppleQualityUtils() {
    }

    /**
     * 给一批歌曲补 bits
     * <p>优先用接口返回的 {@code audioVariants} / {@code audioTraits} 直接映射（零请求）；
     * 两个字段都没有的（老接口响应、部分专辑 relationship 里的曲目）才并发去解析 m3u8，
     * 解析时若含 alac 会再读一次 init 把无损/高解析定准。</p>
     *
     * @param musics 歌曲列表
     */
    public static void fillBits(List<Music> musics) {
        if (musics == null || musics.isEmpty()) {
            return;
        }
        List<Future<List<PlugBrType>>> futures = new ArrayList<>(musics.size());
        for (Music music : musics) {
            List<PlugBrType> fromApi = fromMusic(music);
            if (!fromApi.isEmpty()) {
                //接口已经说清楚支持哪些档位，直接填，不再拉 m3u8
                music.setBits(fromApi);
                futures.add(null);
                continue;
            }
            String adamId = music.getId();
            String url = enhancedHlsUrl(music);
            if (StringUtils.isBlank(adamId) && StringUtils.isBlank(url)) {
                futures.add(null);
                continue;
            }
            futures.add(POOL.submit(() -> querySupportedBits(adamId, url)));
        }
        for (int i = 0; i < musics.size(); i++) {
            Music music = musics.get(i);
            Future<List<PlugBrType>> future = futures.get(i);
            if (future == null) {
                //已经是接口给的档位（或整首没有 id/地址），兜底交给下面的默认值
                if (music.getBits() == null || music.getBits().isEmpty()) {
                    music.setBits(PlugBrType.getAppleFallbackTypes());
                }
                continue;
            }
            List<PlugBrType> bits = null;
            try {
                bits = future.get(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                future.cancel(true);
                log.warn("apple 歌曲[{}] 音质解析失败：{}", music.getId(), e.toString());
            }
            music.setBits(bits == null || bits.isEmpty() ? PlugBrType.getAppleFallbackTypes() : bits);
        }
    }

    /**
     * 从歌曲节点里读 Apple 官方的音质清单
     * <p>两个字段都认：{@code audioVariants}（songs 详情接口，最全）和 {@code audioTraits}
     * （搜索结果/专辑曲目节点里常见，值域和 audioVariants 基本一致）。有 audioVariants 就用它，
     * 没有就退到 audioTraits —— 这样大部分歌零请求就能给出完整档位。</p>
     *
     * @param music 歌曲（dataInfo 是 apple 原始歌曲节点）
     * @return 档位列表，两个字段都没有时返回空列表
     */
    static List<PlugBrType> fromMusic(Music music) {
        if (music == null || music.getDataInfo() == null) {
            return new ArrayList<>();
        }
        JSONObject attributes = music.getDataInfo().getJSONObject("attributes");
        if (attributes == null) {
            return new ArrayList<>();
        }
        List<PlugBrType> bits = fromAudioVariants(attributes.getJSONArray(AUDIO_VARIANTS));
        if (bits.isEmpty()) {
            bits = fromAudioTraits(attributes.getJSONArray(AUDIO_TRAITS));
        }
        return bits;
    }

    /**
     * audioTraits 兜底：它是「标记」不是「流清单」，值可能是 {@code lossless} / {@code hi-res-lossless} /
     * {@code spatial} / {@code dolby-atmos}，不会把 AAC 三档列出来
     * <p>所以只要认出了可播标记，就补上 Apple 每条流都有的有损三档（256/128/HE64），
     * 保证前端拿到的档位不比 m3u8 解析少。</p>
     *
     * @param traits audioTraits 数组
     * @return 档位列表；只有 spatial 之类派生标记时返回空列表
     */
    public static List<PlugBrType> fromAudioTraits(JSONArray traits) {
        Set<PlugBrType> bits = new LinkedHashSet<>();
        if (traits == null || traits.isEmpty()) {
            return new ArrayList<>(bits);
        }
        boolean hires = false;
        boolean lossless = false;
        for (int i = 0; i < traits.size(); i++) {
            String value = traits.getString(i);
            if (StringUtils.isBlank(value)) {
                continue;
            }
            switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "hi-res-lossless" -> hires = true;
                case "lossless" -> lossless = true;
                case "dolby-atmos" -> bits.add(PlugBrType.APPLE_ATMOS_768);
                case "dolby-audio" -> bits.add(PlugBrType.APPLE_AC3_640);
                default -> {
                    //spatial / apple-digital-master 等不是档位
                }
            }
        }
        if (bits.isEmpty() && !hires && !lossless) {
            return new ArrayList<>(bits);
        }
        bits.add(PlugBrType.APPLE_AAC_256);
        bits.add(PlugBrType.APPLE_AAC_128);
        bits.add(PlugBrType.APPLE_AAC_HE_64);
        if (hires) {
            bits.add(PlugBrType.APPLE_ALAC_HIRES_6000);
            lossless = true;
        }
        if (lossless) {
            bits.add(PlugBrType.APPLE_ALAC_2000);
        }
        List<PlugBrType> result = new ArrayList<>(bits);
        result.sort(Comparator.comparing(PlugBrType::getBit));
        return result;
    }

    /**
     * Apple 官方音质清单转成档位，一个档位一个类型
     * <p>接口取值：{@code dolby-atmos}（全景声）、{@code dolby-audio}（5.1/7.1）、
     * {@code hi-res-lossless}（≤24bit/192kHz）、{@code lossless}（≤24bit/48kHz）、
     * {@code lossy-stereo}（有损立体声，清单里固定 256/128/HE64 三档）。</p>
     * <p>高解析和无损<b>同时保留</b>：Apple 对高解析母带的歌同时提供 ≤48kHz 的无损档，
     * 前端要能看到「这首歌既能下高解析、也能下无损」，不能只报最高那一档。</p>
     *
     * @param variants audioVariants 数组
     * @return 按码率升序的档位列表；入参为空返回空列表
     */
    public static List<PlugBrType> fromAudioVariants(JSONArray variants) {
        Set<PlugBrType> bits = new LinkedHashSet<>();
        if (variants == null || variants.isEmpty()) {
            return new ArrayList<>(bits);
        }
        boolean hires = false;
        boolean lossless = false;
        for (int i = 0; i < variants.size(); i++) {
            String value = variants.getString(i);
            if (StringUtils.isBlank(value)) {
                continue;
            }
            switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "hi-res-lossless" -> hires = true;
                case "lossless" -> lossless = true;
                case "dolby-atmos" -> bits.add(PlugBrType.APPLE_ATMOS_768);
                case "dolby-audio" -> bits.add(PlugBrType.APPLE_AC3_640);
                case "lossy-stereo" -> {
                    //有损立体声在清单里始终有 256 / 128 / HE64 三条流
                    bits.add(PlugBrType.APPLE_AAC_256);
                    bits.add(PlugBrType.APPLE_AAC_128);
                    bits.add(PlugBrType.APPLE_AAC_HE_64);
                }
                default -> {
                    //spatial 等派生标记不是独立可下载档位，忽略
                }
            }
        }
        if (hires) {
            bits.add(PlugBrType.APPLE_ALAC_HIRES_6000);
            //高解析母带的歌必然也能下 48kHz 以内的无损
            lossless = true;
        }
        if (lossless) {
            bits.add(PlugBrType.APPLE_ALAC_2000);
        }
        List<PlugBrType> result = new ArrayList<>(bits);
        result.sort(Comparator.comparing(PlugBrType::getBit));
        return result;
    }

    /**
     * 解析一首歌支持的音质
     * <p>
     * 取播放列表的顺序：wrapper-lite `GET /m3u8` → wrapper-lite `GET /webplayback`
     * → 歌曲自带 enhancedHls 地址（直连 Apple CDN，需要 token 有效）。
     * </p>
     *
     * @param adamId         歌曲 id（为 null 时跳过 wrapper-lite，直接走 enhancedHls）
     * @param enhancedHlsUrl 歌曲的 enhancedHls 地址，可空
     * @return 按码率升序的音质列表，解析不出时返回空列表
     */
    public static List<PlugBrType> querySupportedBits(String adamId, String enhancedHlsUrl) {
        String cacheKey = StringUtils.isNotBlank(adamId) ? adamId : enhancedHlsUrl;
        if (StringUtils.isBlank(cacheKey)) {
            return new ArrayList<>();
        }
        List<PlugBrType> cached = CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        //wrapper /m3u8 返回的是清单 URL（不是清单文本），先拉成文本再解析
        String m3u8 = WrapperLiteApiUtils.m3u8(adamId);
        //清单地址（相对路径的基准），同时也是读 init 段的前提；只有文本时留空
        String baseUrl = null;
        if (isPlaylistUrl(m3u8)) {
            baseUrl = m3u8.trim();
            String fetched = fetchM3u8(baseUrl);
            if (StringUtils.isNotBlank(fetched)) {
                m3u8 = fetched;
            }
        }
        if (StringUtils.isBlank(m3u8) || isPlaylistUrl(m3u8)) {
            String webplayback = WrapperLiteApiUtils.webplayback(adamId);
            if (StringUtils.isNotBlank(webplayback)) {
                m3u8 = webplayback;
                baseUrl = isPlaylistUrl(webplayback) ? webplayback.trim() : null;
            }
        }
        if (StringUtils.isBlank(m3u8)) {
            baseUrl = StringUtils.isNotBlank(enhancedHlsUrl) ? enhancedHlsUrl.trim() : null;
            m3u8 = fetchM3u8(enhancedHlsUrl);
        }
        List<PlugBrType> bits = parseBits(m3u8);
        //清单里 alac 两档同名，带宽只是粗判；能拿到清单地址就再读一次 init 的 alac 参数定准
        if (containsAlac(bits)) {
            PlugBrType exact = resolveAlacBit(m3u8, baseUrl);
            if (exact != null) {
                bits.remove(PlugBrType.APPLE_ALAC_2000);
                bits.remove(PlugBrType.APPLE_ALAC_HIRES_6000);
                bits.add(exact);
                bits.sort(Comparator.comparing(PlugBrType::getBit));
            }
        }
        //只缓存解析出结果的情况，wrapper 临时挂掉时下次还会重试
        if (!bits.isEmpty()) {
            if (CACHE.size() > CACHE_LIMIT) {
                CACHE.clear();
            }
            CACHE.put(cacheKey, bits);
        }
        return bits;
    }

    /**
     * 结果里有没有 alac 档（无损或高解析）
     */
    private static boolean containsAlac(List<PlugBrType> bits) {
        return bits.contains(PlugBrType.APPLE_ALAC_2000) || bits.contains(PlugBrType.APPLE_ALAC_HIRES_6000);
    }

    /**
     * 读 alac 那条流的 init 段，按真实采样率定档（&gt;48kHz 才是高解析）
     * <p>清单里 alac 两档同名同编码器，只有 ALACSpecificConfig 能说清楚；
     * 拿不到清单地址 / init 拉不到时返回 null，调用方保留带宽粗判的结果。</p>
     *
     * @param master  主清单文本
     * @param baseUrl 主清单地址（相对路径的基准）
     * @return 精确档位；判不出来返回 null
     */
    private static PlugBrType resolveAlacBit(String master, String baseUrl) {
        if (StringUtils.isBlank(master) || StringUtils.isBlank(baseUrl)) {
            return null;
        }
        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMaster(plan, master);
        for (AppleStreamUtils.Variant variant : plan.getVariants()) {
            String codec = AppleStreamUtils.codecOf(variant);
            if (StringUtils.isBlank(codec) || !codec.toLowerCase(Locale.ROOT).contains("alac")) {
                continue;
            }
            QualityProbe probe = inspect(new Candidate(variant.getUri(), variant.getBandwidth(), codec), baseUrl);
            if (probe == null || probe.getSampleRate() == null) {
                //这条 alac 流的 init 没读到，换下一条试；全都不行就返回 null 交给带宽粗判
                continue;
            }
            return probe.getSampleRate() > 48_000
                    ? PlugBrType.APPLE_ALAC_HIRES_6000 : PlugBrType.APPLE_ALAC_2000;
        }
        return null;
    }

    // ---------------------------------------------------------------- 逐条音频流探测

    /**
     * 探测结果缓存时长
     * <p>清单签名有有效期，但一首歌的档位（有没有无损/高解析/全景声）基本不动，
     * 10 分钟内重复问直接给缓存，避免前端每刷新一次就打一遍 CDN。</p>
     */
    private static final long PROBE_TTL_MS = 10 * 60 * 1000L;

    /**
     * 探测结果缓存：adamId -> 结果
     */
    private static final Map<String, ProbeResult> PROBE_CACHE = new ConcurrentHashMap<>();

    /**
     * init 段最多取多少字节
     * <p>alac magic cookie 和 esds 都在 moov 开头，64KB 足够；用 Range 只取头部，不整段下。</p>
     */
    private static final int INIT_PROBE_BYTES = 64 * 1024;

    /**
     * AAC 采样率索引表（AudioSpecificConfig 里的 samplingFrequencyIndex）
     */
    private static final int[] AAC_SAMPLE_RATES = {96000, 88200, 64000, 48000, 44100, 32000, 24000,
            22050, 16000, 12000, 11025, 8000, 7350};

    /**
     * E-AC-3 的 acmod（音频编码模式）对应的声道数，0 是 1+1 双单声道
     */
    private static final int[] ACMOD_CHANNELS = {2, 1, 2, 3, 3, 4, 4, 5};

    /**
     * 清单属性：{@code KEY="value"} 和 {@code KEY=value} 两种写法
     */
    private static final Pattern ATTR_PAIR = Pattern.compile("([A-Za-z0-9-]+)=(?:\"([^\"]*)\"|([^,\"]+))");

    /**
     * 逐条音频流探测：这首歌的清单里到底有哪几条流、各自什么编码、采样率、位深、声道
     * <p>
     * 和 {@link #querySupportedBits} 的区别：那个只把清单映射成「档位」（够 UI 用、但 alac 两档同名、
     * aac 三档只能看编码器名），这个会<b>真的去读每条流的 init 段</b>：alac 的 ALACSpecificConfig、
     * aac 的 esds/AudioSpecificConfig，所以能给出 24bit/96kHz 这种确切值。
     * </p>
     * <p>
     * 代价是每首歌要发 2N 次请求（N = 清单里的音频流数，一般 3~5 条）：主清单 1 次 + 每个变体
     * 媒体清单 1 次 + init 头部 1 次。只适合详情页/排障按需调用，别放进搜索列表。
     * </p>
     *
     * @param adamId 歌曲 id
     * @return 探测结果（不会返回 null；失败原因写在 notes 里）
     */
    public static ProbeResult probe(String adamId) {
        if (StringUtils.isBlank(adamId)) {
            ProbeResult empty = new ProbeResult();
            empty.getNotes().add("adamId 不能为空");
            return empty;
        }
        ProbeResult cached = PROBE_CACHE.get(adamId);
        if (cached != null && System.currentTimeMillis() - cached.getProbedAt() < PROBE_TTL_MS) {
            return cached;
        }
        ProbeResult result = new ProbeResult();
        result.setAdamId(adamId);
        result.setProbedAt(System.currentTimeMillis());

        String master = WrapperLiteApiUtils.m3u8(adamId);
        String baseUrl = null;
        if (isPlaylistUrl(master)) {
            baseUrl = master.trim();
            result.setPlaylistSource("/m3u8");
            master = AppleStreamUtils.fetchText(baseUrl);
        } else if (StringUtils.isNotBlank(master) && master.contains("#EXTM3U")) {
            result.setPlaylistSource("/m3u8(文本)");
        }
        if (StringUtils.isBlank(master)) {
            String fallback = WrapperLiteApiUtils.webplayback(adamId);
            result.setPlaylistSource("/webplayback");
            if (isPlaylistUrl(fallback)) {
                baseUrl = fallback.trim();
                master = AppleStreamUtils.fetchText(baseUrl);
            } else {
                master = fallback;
            }
        }
        if (StringUtils.isBlank(master)) {
            result.getNotes().add("wrapper 没返回播放清单（不可达/未登录/歌曲不可播）：先查 plug.apple.wrapperurl 与 wrapper 登录态");
            return result;
        }
        result.setMasterUrl(baseUrl);

        AppleStreamUtils.StreamPlan plan = new AppleStreamUtils.StreamPlan();
        AppleStreamUtils.parseMaster(plan, master);
        List<Candidate> candidates = new ArrayList<>();
        for (AppleStreamUtils.Variant variant : plan.getVariants()) {
            candidates.add(new Candidate(variant.getUri(), variant.getBandwidth(),
                    AppleStreamUtils.codecOf(variant)));
        }
        if (candidates.isEmpty()) {
            //没有 STREAM-INF：音频流往往写在 EXT-X-MEDIA 里
            for (AppleStreamUtils.AudioGroup group : plan.getAudioGroups()) {
                candidates.add(new Candidate(group.getUri(), 0, group.getName()));
            }
        }
        if (candidates.isEmpty()) {
            //拿到的就是媒体清单本身，只有一条流，编码器只能从 init 里认
            result.getNotes().add("清单里没有 EXT-X-STREAM-INF：只拿到一条流，档位由 wrapper 决定，按 init 实际参数报");
            candidates.add(new Candidate(baseUrl, 0, null));
        }
        for (Candidate candidate : candidates) {
            QualityProbe probe = inspect(candidate, baseUrl);
            if (probe != null) {
                result.getQualities().add(probe);
            }
        }
        dedupe(result);
        if (result.getQualities().isEmpty()) {
            result.getNotes().add("清单里的音频流一条也没解析出来：看 wrapper 日志（清单地址可能是相对路径，或缺签名）");
        }
        if (!result.getQualities().isEmpty()) {
            if (PROBE_CACHE.size() > CACHE_LIMIT) {
                PROBE_CACHE.clear();
            }
            PROBE_CACHE.put(adamId, result);
        }
        return result;
    }

    /**
     * 探测一条音频流：拉它的媒体清单 → EXT-X-MAP 的 init 段 → 从盒子里读真实参数
     *
     * @param candidate 一条变体（或音频组、或唯一的媒体清单）
     * @param baseUrl   主清单地址，用来把相对路径补全
     * @return 探测结果；连媒体清单地址都没有时返回 null
     */
    private static QualityProbe inspect(Candidate candidate, String baseUrl) {
        String mediaUrl = absoluteUrl(candidate.getUri(), baseUrl);
        if (StringUtils.isBlank(mediaUrl)) {
            return null;
        }
        QualityProbe probe = new QualityProbe();
        probe.setMediaPlaylistUrl(mediaUrl);
        probe.setBandwidth(candidate.getBandwidth());
        probe.setCodecHint(candidate.getCodec());
        if (!isAbsolute(mediaUrl)) {
            probe.setNote("媒体清单是相对路径（" + mediaUrl + "），没有基准地址，没法读参数");
            return probe;
        }
        String media = AppleStreamUtils.fetchText(mediaUrl);
        if (StringUtils.isBlank(media)) {
            probe.setNote("媒体清单拉不下来（签名过期或 CDN 不可达）：" + mediaUrl);
            return probe;
        }
        String initUri = null;
        String mediaCodecs = null;
        long initLength = -1;
        long initOffset = 0;
        for (String raw : media.split("\\R")) {
            String line = raw.trim();
            if (line.startsWith("#EXT-X-MAP:")) {
                Map<String, String> attrs = attrsOf(line);
                initUri = attrs.get("URI");
                String range = attrs.get("BYTERANGE");
                if (StringUtils.isNotBlank(range)) {
                    String[] parts = range.split("@");
                    initLength = parseLongOrZero(parts[0], -1);
                    initOffset = parts.length > 1 ? parseLongOrZero(parts[1], 0) : 0;
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                //媒体清单里偶尔也带 STREAM-INF，CODECS 可以当兜底线索
                mediaCodecs = attrsOf(line).get("CODECS");
            }
        }
        if (StringUtils.isBlank(initUri) && StringUtils.isNotBlank(mediaCodecs)) {
            probe.setNote("清单里没有 EXT-X-MAP，拿不到 init：只能按清单编码器 " + mediaCodecs + " 粗略判断");
            probe.setCodecHint(mediaCodecs);
            resolveBit(probe);
            return probe;
        }
        probe.setInitUrl(absoluteUrl(initUri, mediaUrl));
        if (StringUtils.isNotBlank(probe.getInitUrl())) {
            byte[] init = AppleStreamUtils.fetchRange(probe.getInitUrl(), Math.max(initOffset, 0),
                    initLength > 0 ? initLength : INIT_PROBE_BYTES);
            if (init != null && init.length > 0) {
                fillFromInit(probe, init);
            } else {
                probe.setNote("init 段拉不下来，采样率/位深只能按清单猜");
            }
        }
        resolveBit(probe);
        return probe;
    }

    /**
     * 从 init 段里读真实音频参数
     * <p>三种盒子各管一摊：</p>
     * <ul>
     *     <li>{@code alac}：ALACSpecificConfig 里直接写 bitDepth / numChannels / sampleRate；</li>
     *     <li>{@code esds}：AAC 的 AudioSpecificConfig 里是「对象类型 + 采样率索引 + 声道数」，
     *         HE-AAC 的核心采样率要 ×2 才是输出采样率；</li>
     *     <li>{@code dec3}：E-AC-3（全景声）只有码率和声道数，采样率写在码流里，这里给不出来。</li>
     * </ul>
     */
    static void fillFromInit(QualityProbe probe, byte[] init) {
        AppleStreamUtils.Box alac = AppleStreamUtils.findDeep(init, 0, init.length, "alac");
        if (alac != null && alac.body() + 28 <= alac.end()) {
            probe.setBitDepth(init[alac.body() + 9] & 0xFF);
            probe.setChannels(init[alac.body() + 13] & 0xFF);
            long sampleRate = readU32(init, alac.body() + 24);
            if (sampleRate > 0 && sampleRate <= 768_000) {
                probe.setSampleRate((int) sampleRate);
            }
            probe.setCodec("alac");
            probe.setLossless(true);
            return;
        }
        AppleStreamUtils.Box esds = AppleStreamUtils.findDeep(init, 0, init.length, "esds");
        if (esds != null) {
            AscInfo asc = parseAsc(init, esds.body(), esds.end());
            if (asc != null) {
                probe.setSampleRate(asc.getSampleRate());
                probe.setChannels(asc.getChannels());
                probe.setCodec(asc.isSbr() ? "aac-he" : "aac");
                probe.setBaseSampleRate(asc.getBaseSampleRate());
                probe.setSbr(asc.isSbr());
            } else {
                probe.setCodec("aac");
            }
            return;
        }
        AppleStreamUtils.Box dec3 = AppleStreamUtils.findDeep(init, 0, init.length, "dec3");
        if (dec3 != null) {
            //dec3: data_rate(13bit) + num_ind_sub(3bit)，码率单位 kbps；后面每个子流再写 fscod/bsid/acmod/lfeon
            if (dec3.body() + 4 <= dec3.end()) {
                int word = ((init[dec3.body()] & 0xFF) << 8) | (init[dec3.body() + 1] & 0xFF);
                int dataRate = (word >> 3) & 0x1FFF;
                if (dataRate > 0) {
                    probe.setBandwidth((long) dataRate * 1000);
                }
                //第 3 个字节起是第一个子流：asvc(1) bsmod(3) acmod(3) lfeon(1)
                int acmod = (init[dec3.body() + 3] & 0xFF) >> 1 & 0x07;
                boolean lfeon = (init[dec3.body() + 3] & 0x01) == 1;
                probe.setChannels(ACMOD_CHANNELS[acmod] + (lfeon ? 1 : 0));
            }
            probe.setCodec("atmos");
            probe.setNote("E-AC-3(全景声)：采样率写在码流里（一般是 48kHz 核 + JOC），init 段给不出确切采样率");
            return;
        }
        if (AppleStreamUtils.findDeep(init, 0, init.length, "mp4a") != null) {
            probe.setCodec("aac");
            probe.setNote("init 里没找到 esds，AAC 采样率未解析");
        }
    }

    /**
     * init 是完整的 moov 时，前面可能有 ftyp/moov 等，esds 里的标签是嵌套描述符
     * <p>不按 ES_Descriptor 一层层解，直接找 {@code 0x05}（DecoderSpecificInfo）标签后跟的
     * AudioSpecificConfig：长度用 7bit 变长编码，最多 4 字节。</p>
     */
    private static AscInfo parseAsc(byte[] data, int start, int end) {
        int limit = Math.min(end, data.length) - 4;
        for (int i = Math.max(start, 0); i < limit; i++) {
            if ((data[i] & 0xFF) != 0x05) {
                continue;
            }
            int p = i + 1;
            int length = 0;
            int shift = 0;
            boolean ok = false;
            for (int n = 0; n < 4 && p < end; n++) {
                int b = data[p++] & 0xFF;
                length = (length << 7) | (b & 0x7F);
                shift++;
                if ((b & 0x80) == 0) {
                    ok = true;
                    break;
                }
            }
            if (!ok || length < 2 || p + 2 > end) {
                //0x05 也可能是随机字节，长度不合理就继续往后找
                continue;
            }
            AscInfo info = decodeAsc(data, p);
            if (info != null) {
                return info;
            }
        }
        return null;
    }

    /**
     * 解 AudioSpecificConfig 前两个字节：aot(5) + freqIndex(4) + channelConfig(4)
     */
    private static AscInfo decodeAsc(byte[] data, int p) {
        int word = ((data[p] & 0xFF) << 8) | (data[p + 1] & 0xFF);
        int aot = (word >> 11) & 0x1F;
        int freqIndex = (word >> 7) & 0x0F;
        int channelConfig = (word >> 3) & 0x0F;
        if (freqIndex >= AAC_SAMPLE_RATES.length) {
            //15 = 显式采样率（后面跟 24bit），Apple 不用，遇到就当解析失败
            return null;
        }
        AscInfo info = new AscInfo();
        info.setBaseSampleRate(AAC_SAMPLE_RATES[freqIndex]);
        //AOT 5/29 是 SBR（HE-AAC）：码流里的核心采样率，输出翻倍
        info.setSbr(aot == 5 || aot == 29);
        info.setSampleRate(info.isSbr() ? info.getBaseSampleRate() * 2 : info.getBaseSampleRate());
        //channelConfig：1~6 是单声道到 5.1，7 表示 7.1（8 声道）
        info.setChannels(channelConfig == 7 ? 8 : channelConfig);
        return info;
    }

    /**
     * 探测结果落到档位上：编码器 + 采样率 → {@link PlugBrType}
     */
    static void resolveBit(QualityProbe probe) {
        String codec = StringUtils.isBlank(probe.getCodec()) ? probe.getCodecHint() : probe.getCodec();
        PlugBrType bit = bitOf(codec, probe.getSampleRate());
        if (bit == null) {
            probe.setNote(appendNote(probe.getNote(), "编码器 " + codec + " 没有对应档位"));
            return;
        }
        probe.setQualityId(bit.getId());
        probe.setQuality(bit.getValue());
        probe.setBit(bit.getBit());
    }

    /**
     * 编码器名（含清单里那些组名写法）+ 采样率 → 档位
     */
    private static PlugBrType bitOf(String codec, Integer sampleRate) {
        if (StringUtils.isBlank(codec)) {
            return null;
        }
        String value = codec.trim().toLowerCase(Locale.ROOT);
        if (value.contains("binaural")) {
            return PlugBrType.APPLE_AAC_BINAURAL_256;
        }
        if (value.contains("downmix")) {
            return PlugBrType.APPLE_AAC_DOWNMIX_256;
        }
        if (value.contains("alac")) {
            //无损两档同名：>48kHz 才是高解析
            return sampleRate != null && sampleRate > 48_000
                    ? PlugBrType.APPLE_ALAC_HIRES_6000 : PlugBrType.APPLE_ALAC_2000;
        }
        if (value.contains("atmos") || value.contains("ec-3") || value.contains("eac3")) {
            return PlugBrType.APPLE_ATMOS_768;
        }
        if (value.equals("ac3") || value.equals("ac-3")) {
            return PlugBrType.APPLE_AC3_640;
        }
        if (value.contains("aac-he") || value.contains("aac_he") || value.contains("mp4a.40.5")
                || value.contains("aache")) {
            return PlugBrType.APPLE_AAC_HE_64;
        }
        if (value.contains("legacy")) {
            return PlugBrType.APPLE_AAC_128;
        }
        if (value.contains("aac") || value.contains("mp4a.40.2")) {
            return PlugBrType.APPLE_AAC_256;
        }
        return null;
    }

    /**
     * 同一条流可能被变体和音频组各报一次：按「档位 + 采样率 + 位深」去重，保留带宽大的那条
     */
    private static void dedupe(ProbeResult result) {
        Map<String, QualityProbe> merged = new LinkedHashMap<>();
        for (QualityProbe probe : result.getQualities()) {
            String key = probe.getQualityId() + "|" + probe.getSampleRate() + "|" + probe.getBitDepth();
            QualityProbe exists = merged.get(key);
            if (exists == null || probe.getBandwidth() > exists.getBandwidth()) {
                merged.put(key, probe);
            }
        }
        List<QualityProbe> list = new ArrayList<>(merged.values());
        list.sort(Comparator.comparingInt((QualityProbe probe) -> probe.getBit() == null ? 0 : probe.getBit())
                .thenComparingInt(probe -> probe.getSampleRate() == null ? 0 : probe.getSampleRate()));
        result.getQualities().clear();
        result.getQualities().addAll(list);
        for (QualityProbe probe : list) {
            if (StringUtils.isNotBlank(probe.getQualityId())) {
                result.getBrTypes().add(probe.getQualityId());
            }
        }
    }

    /**
     * 清单属性解析：{@code KEY="v"} / {@code KEY=v} 都收
     */
    private static Map<String, String> attrsOf(String line) {
        Map<String, String> map = new LinkedHashMap<>();
        Matcher matcher = ATTR_PAIR.matcher(line);
        while (matcher.find()) {
            String key = matcher.group(1).toUpperCase(Locale.ROOT);
            String value = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            map.put(key, value);
        }
        return map;
    }

    /**
     * 相对路径补全：清单里的分片/init 多半是相对路径，基准是清单自己的地址
     */
    private static String absoluteUrl(String url, String baseUrl) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        String value = url.trim();
        if (isAbsolute(value)) {
            return value;
        }
        if (StringUtils.isBlank(baseUrl)) {
            return value;
        }
        try {
            return URI.create(baseUrl).resolve(value).toString();
        } catch (Exception e) {
            int slash = baseUrl.lastIndexOf('/');
            return slash > 0 ? baseUrl.substring(0, slash + 1) + value : value;
        }
    }

    private static boolean isAbsolute(String url) {
        return StringUtils.isNotBlank(url) && url.trim().toLowerCase(Locale.ROOT).startsWith("http");
    }

    private static long readU32(byte[] data, int p) {
        return ((long) (data[p] & 0xFF) << 24) | ((data[p + 1] & 0xFF) << 16)
                | ((data[p + 2] & 0xFF) << 8) | (data[p + 3] & 0xFF);
    }

    private static long parseLongOrZero(String text, long defaultValue) {
        try {
            return Long.parseLong(text.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private static String appendNote(String note, String extra) {
        return StringUtils.isBlank(note) ? extra : note + "；" + extra;
    }

    /**
     * 主清单里的一条候选音频流
     */
    private static final class Candidate {
        private final String uri;
        private final long bandwidth;
        private final String codec;

        private Candidate(String uri, long bandwidth, String codec) {
            this.uri = uri;
            this.bandwidth = bandwidth;
            this.codec = codec;
        }

        private String getUri() {
            return uri;
        }

        private long getBandwidth() {
            return bandwidth;
        }

        private String getCodec() {
            return codec;
        }
    }

    /**
     * 一种音质的真实参数
     */
    @Getter
    @Setter
    public static class QualityProbe {
        /**
         * 对应档位 id（如 apple_alac_hires_6000），识别不出编码器时为 null
         */
        private String qualityId;
        /**
         * 档位 value（alac / aac / atmos…）
         */
        private String quality;
        /**
         * 名义码率（档位排序用，不是实测码率）
         */
        private Integer bit;
        /**
         * 编码器：alac / aac / aac-he / atmos / ac3…，来自 init 段，最准
         */
        private String codec;
        /**
         * 清单里 AUDIO/CODECS 给的编码器线索（init 读不到时用它兜底）
         */
        private String codecHint;
        /**
         * 清单里的 BANDWIDTH（bit/s）
         */
        private long bandwidth;
        /**
         * 采样率 Hz（alac/aac 从 init 读，全景声给不出）
         */
        private Integer sampleRate;
        /**
         * 位深 bit（只有 alac 有）
         */
        private Integer bitDepth;
        /**
         * 声道数
         */
        private Integer channels;
        /**
         * 是否无损
         */
        private boolean lossless;
        /**
         * AAC 是不是 SBR（HE-AAC）：是的话 sampleRate 已经翻倍，baseSampleRate 是码流里的核心采样率
         */
        private boolean sbr;
        /**
         * AAC 核心采样率（HE-AAC 才有意义）
         */
        private Integer baseSampleRate;
        /**
         * 媒体清单地址
         */
        private String mediaPlaylistUrl;
        /**
         * init 段地址（EXT-X-MAP）
         */
        private String initUrl;
        /**
         * 解析备注
         */
        private String note;
    }

    /**
     * 一首歌的探测结果
     */
    @Getter
    @Setter
    public static class ProbeResult {
        private String adamId;
        /**
         * 清单来源：/m3u8 或 /webplayback
         */
        private String playlistSource;
        /**
         * 主清单地址（/m3u8 正常路径才有）
         */
        private String masterUrl;
        /**
         * 每条音频流的真实参数，按名义码率升序
         */
        private List<QualityProbe> qualities = new ArrayList<>();
        /**
         * 支持的档位 id，和搜索接口的 brTypes 同一套值
         */
        private List<String> brTypes = new ArrayList<>();
        /**
         * 解析备注/失败原因
         */
        private List<String> notes = new ArrayList<>();
        /**
         * 探测时间戳，缓存用
         */
        private long probedAt;
    }

    /**
     * AudioSpecificConfig 的解码结果
     */
    private static final class AscInfo {
        private int sampleRate;
        private int baseSampleRate;
        private int channels;
        private boolean sbr;

        private int getSampleRate() {
            return sampleRate;
        }

        private void setSampleRate(int sampleRate) {
            this.sampleRate = sampleRate;
        }

        private int getBaseSampleRate() {
            return baseSampleRate;
        }

        private void setBaseSampleRate(int baseSampleRate) {
            this.baseSampleRate = baseSampleRate;
        }

        private int getChannels() {
            return channels;
        }

        private void setChannels(int channels) {
            this.channels = channels;
        }

        private boolean isSbr() {
            return sbr;
        }

        private void setSbr(boolean sbr) {
            this.sbr = sbr;
        }
    }

    /**
     * 从歌曲的 dataInfo 里取 enhancedHls 地址
     *
     * @param music 歌曲（dataInfo 为 apple 原始歌曲节点）
     * @return m3u8 地址，取不到返回 null
     */
    public static String enhancedHlsUrl(Music music) {
        if (music == null || music.getDataInfo() == null) {
            return null;
        }
        JSONObject attributes = music.getDataInfo().getJSONObject("attributes");
        if (attributes == null) {
            return null;
        }
        JSONObject extendedAssetUrls = attributes.getJSONObject("extendedAssetUrls");
        if (extendedAssetUrls == null) {
            return null;
        }
        return extendedAssetUrls.getString(ENHANCED_HLS);
    }

    // ---------------------------------------------------------------- 内部实现

    /**
     * 判断 wrapper /m3u8 返回的 m3u8 字段是不是清单地址（而不是清单文本）
     */
    private static boolean isPlaylistUrl(String value) {
        if (StringUtils.isBlank(value)) {
            return false;
        }
        String trimmed = value.trim();
        if (!trimmed.toLowerCase(Locale.ROOT).startsWith("http")) {
            return false;
        }
        String path = trimmed;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        return path.toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }

    /**
     * 直连 Apple CDN 拉取 enhancedHls 播放列表，带上当前配置的 token，失败返回空串
     */
    private static String fetchM3u8(String url) {
        if (StringUtils.isBlank(url)) {
            return "";
        }
        Request request = new Request.Builder()
                .url(url)
                .addHeader("authorization", "Bearer " + StringUtils.defaultString(
                        SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_TOKEN)))
                .addHeader("Media-User-Token", StringUtils.defaultString(
                        SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_MEDIAUSERTOKEN)))
                .addHeader("origin", StringUtils.defaultString(
                        SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_ORIGIN)))
                .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0")
                .addHeader("Accept", "*/*")
                .get()
                .build();
        try (Response response = HTTP_CLIENT.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                log.warn("apple 播放列表获取失败，httpCode={}，url={}", response.code(), url);
                return "";
            }
            return response.body().string();
        } catch (Exception e) {
            log.warn("apple 播放列表获取异常：{}，url={}", e.toString(), url);
            return "";
        }
    }

    /**
     * 解析 m3u8 里每条流的音频编码器，映射成音质并去重排序
     * <p>音频流是独立的（{@code EXT-X-MEDIA}），一条 {@code EXT-X-STREAM-INF} 对应一档，
     * 所以这里逐条判断、结果去重即可。</p>
     * <p>包内可见：自测直接喂清单文本，不走网络。</p>
     */
    static List<PlugBrType> parseBits(String m3u8Content) {
        Set<PlugBrType> bits = new LinkedHashSet<>();
        if (StringUtils.isBlank(m3u8Content)) {
            return new ArrayList<>(bits);
        }
        for (String raw : m3u8Content.split("\n")) {
            String line = raw.trim();
            if (!line.startsWith("#EXT-X-STREAM-INF:")) {
                continue;
            }
            addBit(bits, pickBit(line));
        }
        List<PlugBrType> result = new ArrayList<>(bits);
        result.sort(Comparator.comparing(PlugBrType::getBit));
        return result;
    }

    /**
     * 从一条 {@code EXT-X-STREAM-INF} 里判断这一档是什么
     * <p>三层判断，越往下越不可靠：</p>
     * <ol>
     *     <li>{@code AUDIO} 本身就是编码器名（alac / aac / aac-he / atmos），直接采信；</li>
     *     <li>{@code AUDIO} 是组名（aud-alac / aud-aache）：alac / atmos / binaural / downmix
     *         这些 CODECS 里看不出来（Atmos 的 CODECS 只是 ec-3，会被误当成 AC3 5.1），以组名为准；</li>
     *     <li>其余（aac 家族）组名只能靠包含关系猜，{@code CODECS} 里的 profile 更准（mp4a.40.5=HE、40.2=LC）。</li>
     * </ol>
     *
     * @param line 已去空白的 STREAM-INF 行
     * @return 该行的档位；识别不出返回 null
     */
    private static PlugBrType pickBit(String line) {
        long bandwidth = bandwidthOf(line);
        String audio = group(AUDIO_PATTERN, line);
        PlugBrType exact = matchCodecExact(audio);
        if (exact != null) {
            return refineAlac(exact, bandwidth);
        }
        PlugBrType guess = matchCodec(audio);
        if (isDistinctive(guess)) {
            return refineAlac(guess, bandwidth);
        }
        PlugBrType fromCodecs = firstCodec(group(CODECS_PATTERN, line));
        return refineAlac(fromCodecs != null ? fromCodecs : guess, bandwidth);
    }

    /**
     * 这些档位在 CODECS 里表达不出来，只能认 AUDIO 的名字
     */
    private static boolean isDistinctive(PlugBrType bit) {
        return bit == PlugBrType.APPLE_ALAC_2000 || bit == PlugBrType.APPLE_ALAC_HIRES_6000
                || bit == PlugBrType.APPLE_ATMOS_768
                || bit == PlugBrType.APPLE_AAC_BINAURAL_256
                || bit == PlugBrType.APPLE_AAC_DOWNMIX_256;
    }

    /**
     * CODECS 里第一个能识别的编码器，形如 {@code mp4a.40.2,ec-3,hvc1.1.6.L93.B0}
     */
    private static PlugBrType firstCodec(String codecs) {
        if (StringUtils.isBlank(codecs)) {
            return null;
        }
        for (String codec : codecs.split(",")) {
            PlugBrType bit = matchCodec(codec);
            if (bit != null) {
                return bit;
            }
        }
        return null;
    }

    /**
     * 清单里的 BANDWIDTH（bit/s），解析不出返回 0
     */
    private static long bandwidthOf(String line) {
        Matcher matcher = BANDWIDTH_PATTERN.matcher(line);
        if (!matcher.find()) {
            return 0;
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * alac 两档在清单里同名，只能按带宽粗分：带宽够大就记成高解析
     * <p>精确结果由下载链路读 init 里的 alac magic cookie（采样率/位深）确认。</p>
     */
    private static PlugBrType refineAlac(PlugBrType bit, long bandwidth) {
        if (bit == PlugBrType.APPLE_ALAC_2000 && bandwidth >= HIRES_BANDWIDTH) {
            return PlugBrType.APPLE_ALAC_HIRES_6000;
        }
        return bit;
    }

    private static void addBit(Set<PlugBrType> bits, PlugBrType bit) {
        if (bit != null) {
            bits.add(bit);
        }
    }

    private static String group(Pattern pattern, String line) {
        Matcher matcher = pattern.matcher(line);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 编码器名映射到 apple 档位，不认识的返回 null
     * <p>清单里 alac 两档同名，这里先统一返回无损，高解析由 {@link #refineAlac} 按带宽再判。</p>
     */
    private static PlugBrType matchCodec(String codec) {
        if (StringUtils.isBlank(codec)) {
            return null;
        }
        String value = codec.trim().toLowerCase(Locale.ROOT);
        if (value.contains("binaural")) {
            return PlugBrType.APPLE_AAC_BINAURAL_256;
        }
        if (value.contains("downmix")) {
            return PlugBrType.APPLE_AAC_DOWNMIX_256;
        }
        if (value.contains("alac")) {
            return PlugBrType.APPLE_ALAC_2000;
        }
        if (value.contains("atmos")) {
            return PlugBrType.APPLE_ATMOS_768;
        }
        if (value.equals("ac3") || value.equals("ac-3") || value.equals("ec-3")) {
            return PlugBrType.APPLE_AC3_640;
        }
        if (value.equals("aac-legacy") || value.equals("aac_legacy")) {
            return PlugBrType.APPLE_AAC_128;
        }
        if (value.startsWith("aac-he") || value.equals("aac_he") || value.equals("mp4a.40.5")) {
            return PlugBrType.APPLE_AAC_HE_64;
        }
        if (value.equals("aac") || value.equals("mp4a.40.2")) {
            return PlugBrType.APPLE_AAC_256;
        }
        return null;
    }

    /**
     * 严格匹配：只认本身就是编码器名的 AUDIO 值，不做包含判断
     * <p>用来区分 {@code AUDIO="aac-he"}（编码器名，可信）和 {@code AUDIO="aud-aache"}（组名，只能猜）。</p>
     */
    private static PlugBrType matchCodecExact(String codec) {
        if (StringUtils.isBlank(codec)) {
            return null;
        }
        String value = codec.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "alac" -> PlugBrType.APPLE_ALAC_2000;
            case "atmos" -> PlugBrType.APPLE_ATMOS_768;
            case "ac3", "ac-3", "ec-3" -> PlugBrType.APPLE_AC3_640;
            case "aac-legacy", "aac_legacy" -> PlugBrType.APPLE_AAC_128;
            case "aac-he", "aac_he", "mp4a.40.5" -> PlugBrType.APPLE_AAC_HE_64;
            case "aac", "mp4a.40.2" -> PlugBrType.APPLE_AAC_256;
            case "aac-binaural" -> PlugBrType.APPLE_AAC_BINAURAL_256;
            case "aac-downmix" -> PlugBrType.APPLE_AAC_DOWNMIX_256;
            default -> null;
        };
    }
}
