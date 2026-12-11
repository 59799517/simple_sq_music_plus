package com.sqmusicplus.v3.plug.apple.utils;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import lombok.extern.slf4j.Slf4j;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * wrapper-lite 原生接口客户端（默认 {@code http://127.0.0.1:12340}）
 * <p>
 * wrapper-lite 自己只暴露这几个公开路由，没有登录/验证码能力（登录态落在它的数据卷里）：
 * <ul>
 *     <li>GET /status 探活，返回账号可服务的地区</li>
 *     <li>GET /m3u8?adamId= 音频流清单（未解密，内含 skd:// 密钥引用），音质就从这里解析</li>
 *     <li>GET /key?adamId=&uri= 把 skd:// 换成解密密钥</li>
 *     <li>GET /lyrics?adamId=&syllable=&language=&script= 歌词</li>
 *     <li>GET /webplayback?adamId= 网页播放器版 m3u8，走另一套 Apple 接口</li>
 *     <li>POST /license Widevine / PlayReady 许可证</li>
 * </ul>
 * 响应统一为 {@code {"code":0,"msg":"SUCCESS","data":{...}}}，HTTP 状态码恒为 200，只认 code==0。
 * </p>
 *
 * @author shang
 */
@Slf4j
public final class WrapperLiteApiUtils {

    /**
     * 未配置时默认本机 wrapper-lite 端口
     */
    private static final String DEFAULT_API_URL = "http://127.0.0.1:12340";

    /**
     * 环境变量兜底，方便 docker 部署时不改数据库
     */
    private static final String ENV_API_URL = "APPLE_WRAPPER_URL";

    /**
     * 老的环境变量名，做一下兼容
     */
    private static final String ENV_API_URL_LEGACY = "APPLE_WRAPPER_LITE_URL";

    private static final int SUCCESS_CODE = 0;

    /**
     * /m3u8、/key 内部要等 wrapper 请求 Apple，读超时给足
     * <p>
     * {@code retryOnConnectionFailure} 必须开着：wrapper-lite 自己的 HTTP 服务有空闲超时，会先一步关掉
     * keep-alive 连接，而 OkHttp 连接池里的连接还"看起来活着"，第一次复用必然立刻 EOF
     * （{@code unexpected end of stream} / {@code \n not found: limit=0}）。关掉重试等于把这种
     * 正常的连接过期直接暴露成业务失败，搜索时一批歌同时命中就是日志里刷屏的那种堆栈。
     * </p>
     * <p>
     * 连接池空闲时间也压到 30 秒，别长时间攥着对端早就关掉的连接。
     * </p>
     */
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .connectionPool(new ConnectionPool(8, 30, TimeUnit.SECONDS))
            .build();

    /**
     * 幂等 GET 的最大尝试次数（含首次），连接层瞬时异常时重发
     */
    private static final int MAX_ATTEMPTS = 3;

    /**
     * 重试前的退避基数，按尝试次数线性递增
     */
    private static final long RETRY_BACKOFF_MS = 120L;

    private WrapperLiteApiUtils() {
    }

    /**
     * 探活（`GET /status`），未登录也能返回；只有 code==0 才算服务可用
     *
     * @return 服务可用返回 true
     */
    public static boolean isReachable() {
        return get("/status") != null;
    }

    /**
     * 探活并取账号可服务的地区
     *
     * @return `GET /status` 的 regions；服务不可达返回 null（区别于"可达但没有地区"的空列表）
     */
    public static List<String> serviceRegions() {
        JSONObject data = get("/status");
        if (data == null) {
            return null;
        }
        List<String> regions = new ArrayList<>();
        JSONArray array = data.getJSONArray("regions");
        if (array != null) {
            for (int i = 0; i < array.size(); i++) {
                String region = array.getString(i);
                if (region != null && !region.isBlank()) {
                    regions.add(region);
                }
            }
        }
        return regions;
    }

    /**
     * Apple 的「共享 prefetch 密钥」URI
     * <p>很多曲目的 {@code EXT-X-KEY} 写的都是这一条固定值（不是每首歌一个 skd 串）。wrapper 对它有特殊
     * 处理：<b>只接受 adamId=0</b>，传真实歌曲 id 会被直接拒绝（HTTP 200 + code=400
     * {@code invalid uri for adamId}）。原因见 wrapper 源码 handle_key 的注释：
     * 这条 URI 换取的是共享的上下文模板，不是某首歌的密钥。</p>
     */
    public static final String PREFETCH_KEY_URI = "skd://itunes.apple.com/P000000000/s1/e1";

    /**
     * 问 wrapper /key 时该用哪个 adamId
     * <p>prefetch 密钥必须用 {@code 0}，否则 wrapper 直接 400；其他 skd 串用真实歌曲 id。</p>
     *
     * @param adamId 歌曲 id
     * @param keyUri m3u8 里 EXT-X-KEY 的 URI
     * @return 实际要传给 wrapper 的 adamId
     */
    public static String keyRequestAdamId(String adamId, String keyUri) {
        if (isPrefetchKey(keyUri)) {
            return "0";
        }
        return adamId;
    }

    /**
     * 是不是 Apple 的共享 prefetch 密钥 URI
     */
    public static boolean isPrefetchKey(String keyUri) {
        return keyUri != null && PREFETCH_KEY_URI.equalsIgnoreCase(keyUri.trim());
    }

    /**
     * 把 m3u8 里 {@code #EXT-X-KEY} 的 {@code skd://} 换成解密用的 contentKey
     *
     * @param adamId 歌曲 id
     * @param keyUri m3u8 里 EXT-X-KEY 的 URI 属性（完整 skd:// 串）
     * @return contentKey（base64 的 16 字节）；失败返回 null
     */
    public static String contentKey(String adamId, String keyUri) {
        JSONObject data = keyPayload(adamId, keyUri);
        String contentKey = data == null ? null : data.getString("contentKey");
        return contentKey == null || contentKey.isBlank() ? null : contentKey.trim();
    }

    /**
     * 调 wrapper {@code /key}，返回原始 data（contentKey、ctx/state 模板等）
     * <p>prefetch 密钥会自动改用 adamId=0，否则 wrapper 固定返回 400 {@code invalid uri for adamId}。</p>
     *
     * @param adamId 歌曲 id
     * @param keyUri m3u8 里 EXT-X-KEY 的 URI
     * @return data 对象；失败返回 null
     */
    public static JSONObject keyPayload(String adamId, String keyUri) {
        if (adamId == null || adamId.isBlank() || keyUri == null || keyUri.isBlank()) {
            return null;
        }
        String requestId = keyRequestAdamId(adamId, keyUri);
        if (!requestId.equals(adamId)) {
            log.info("apple 该曲用共享 prefetch 密钥，/key 改用 adamId=0 换取（真实 id={} 会被 wrapper 拒绝）", adamId);
        }
        return get("/key?adamId=" + encode(requestId) + "&uri=" + encode(keyUri));
    }

    /**
     * 取音频流 m3u8 文本（含 #EXT-X-STREAM-INF 的 AUDIO/CODECS，音质档位从这里解析）
     *
     * @param adamId 歌曲 id（链接里 ?i= 后面那串）
     * @return m3u8 全文；未登录、歌曲不可播等情况返回 null
     */
    public static String m3u8(String adamId) {
        if (adamId == null || adamId.isBlank()) {
            return null;
        }
        JSONObject data = get("/m3u8?adamId=" + encode(adamId));
        String m3u8 = data == null ? null : data.getString("m3u8");
        return m3u8 == null || m3u8.isBlank() ? null : m3u8;
    }

    /**
     * 取网页播放器版 m3u8，结构和 /m3u8 一致但走另一套 Apple 接口，/m3u8 拿不到时用它兜底
     *
     * @param adamId 歌曲 id
     * @return m3u8 全文；失败返回 null
     */
    public static String webplayback(String adamId) {
        if (adamId == null || adamId.isBlank()) {
            return null;
        }
        JSONObject data = get("/webplayback?adamId=" + encode(adamId));
        String m3u8 = data == null ? null : data.getString("m3u8");
        return m3u8 == null || m3u8.isBlank() ? null : m3u8;
    }

    /**
     * wrapper-lite 服务地址：数据库配置 plug.apple.wrapperurl → 环境变量 → 默认 127.0.0.1:12340
     */
    public static String resolveApiUrl() {
        String url = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_WRAPPER_URL);
        if (url == null || url.isBlank()) {
            url = System.getenv(ENV_API_URL);
        }
        if (url == null || url.isBlank()) {
            url = System.getenv(ENV_API_URL_LEGACY);
        }
        if (url == null || url.isBlank()) {
            url = DEFAULT_API_URL;
        }
        url = url.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    /**
     * GET 请求，成功（code==0）返回 data，失败返回 null
     * <p>只在连接层异常（对端关连接、超时、连接被拒）时重发；wrapper 返回的业务错误不重试。</p>
     */
    private static JSONObject get(String pathAndQuery) {
        String url = resolveApiUrl() + pathAndQuery;
        AppleDownloadTrace.debug("wrapper 请求：{}", url);
        Exception lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            long start = System.nanoTime();
            try (Response response = HTTP_CLIENT.newCall(new Request.Builder().url(url).get().build()).execute()) {
                return readData(response, pathAndQuery, start);
            } catch (IOException e) {
                lastError = e;
                long cost = (System.nanoTime() - start) / 1_000_000L;
                if (attempt < MAX_ATTEMPTS) {
                    //连接过期的重试是常态，这里不打堆栈，避免一次搜索刷出 8 份 21 层调用栈
                    AppleDownloadTrace.warn("wrapper 连接异常（{}ms，第 {}/{} 次）：{}，url={}，稍后重试",
                            cost, attempt, MAX_ATTEMPTS, e.toString(), url);
                    sleepQuietly(RETRY_BACKOFF_MS * attempt);
                }
            } catch (Exception e) {
                AppleDownloadTrace.warn("wrapper 调用异常（{}ms）：{}，url={}",
                        (System.nanoTime() - start) / 1_000_000L, e.toString(), url, e);
                return null;
            }
        }
        AppleDownloadTrace.warn("wrapper 调用失败（已尝试 {} 次）：{}，url={}；"
                        + "若持续出现请确认 wrapper-lite 是否在跑（docker logs wrapper-lite_test）以及登录态是否还有效",
                MAX_ATTEMPTS, lastError == null ? "未知错误" : lastError.toString(), url, lastError);
        return null;
    }

    /**
     * 把响应解析成 data 节点
     * <p>空响应、非 json、code!=0 都属于 wrapper 明确返回的业务失败，直接返回 null，不重试。</p>
     *
     * @param response     OkHttp 响应（调用方负责关闭）
     * @param pathAndQuery 请求路径，仅用于日志
     * @param startNanos   请求开始时间，用于算耗时
     * @return data 节点；响应没有 data 节点时返回空对象
     * @throws IOException 读响应体时连接中断，交给上层重试
     */
    private static JSONObject readData(Response response, String pathAndQuery, long startNanos) throws IOException {
        int httpCode = response.code();
        String text = response.body() == null ? "" : response.body().string();
        long cost = (System.nanoTime() - startNanos) / 1_000_000L;
        if (text.isBlank()) {
            AppleDownloadTrace.warn("wrapper 返回空响应：httpCode={}，耗时 {}ms，{}", httpCode, cost, pathAndQuery);
            return null;
        }
        JSONObject json = JSON.parseObject(text);
        if (json == null) {
            AppleDownloadTrace.warn("wrapper 响应不是 json：httpCode={}，耗时 {}ms，内容={}", httpCode, cost,
                    AppleDownloadTrace.abbr(text, 300));
            return null;
        }
        int code = json.getIntValue("code", -1);
        if (code != SUCCESS_CODE) {
            AppleDownloadTrace.warn("wrapper 调用失败：{}，httpCode={}，耗时 {}ms，code={}，msg={}",
                    pathAndQuery, httpCode, cost, code, json.getString("msg"));
            return null;
        }
        JSONObject data = json.getJSONObject("data");
        if (data == null) {
            AppleDownloadTrace.warn("wrapper 响应没有 data 节点：{}，httpCode={}，耗时 {}ms，顶层字段={}",
                    pathAndQuery, httpCode, cost, json.keySet());
            return new JSONObject();
        }
        AppleDownloadTrace.info("wrapper 响应：{}，httpCode={}，耗时 {}ms，{} 字符，data 字段={}",
                pathAndQuery.startsWith("/key") ? "/key" : pathAndQuery, httpCode, cost, text.length(),
                data.keySet());
        return data;
    }

    /**
     * 退避等待，被打断时保留中断标记直接返回
     *
     * @param millis 等待毫秒数
     */
    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
