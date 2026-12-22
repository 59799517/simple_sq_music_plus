//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import com.alibaba.fastjson2.JSONArray;
// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.utils.OkHttpUtils;
// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.Data;
// import lombok.extern.slf4j.Slf4j;
// import okhttp3.Cookie;
// import okhttp3.HttpUrl;
// import okhttp3.Response;

// import java.io.UnsupportedEncodingException;
// import java.net.URLEncoder;
// import java.util.ArrayList;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;

// /**
//  * @Classname QishuiRequestUtil
//  * @Description 汽水音乐请求工具
//  * <p>
//  * 所有请求统一走 {@link OkHttpUtils}；固定 query 与固定请求头（含 X-Helios / X-Medusa 加密参数）
//  * 集中在此构造，取值全部来自 {@link QishuiConfig}（application-qishui.yml）。
//  * </p>
//  * <p>
//  * 由于 OkHttpUtils.sync() 失败时返回 "请求失败：xxx" 字符串而不抛异常，
//  * 这里统一收敛失败判断，业务层只会拿到「解析成功的 JSONObject」或 null。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// @Slf4j
// public class QishuiRequestUtil {

//     /**
//      * 扫码轮询专用 client（不跟随重定向），延迟初始化
//      */
//     private static volatile okhttp3.OkHttpClient qrPollClient;

//     /**
//      * OkHttpUtils 失败时的返回前缀
//      */
//     private static final String FAIL_PREFIX = "请求失败";

//     /**
//      * 分享页路由数据标记（页面内联的 _ROUTER_DATA 变量）
//      */
//     private static final String ROUTER_DATA_MARKER = "_ROUTER_DATA";

//     private QishuiRequestUtil() {
//     }

//     // ------------------------------------------------------------------ query / header

//     /**
//      * 构造 /luna/pc/** 的固定 query
//      *
//      * @param config 插件配置
//      * @param cursor 分页偏移（可为 null）
//      * @param count  每页条数（可为 null）
//      */
//     public static Map<String, String> pcQuery(QishuiConfig config, Long cursor, Integer count) {
//         Map<String, String> query = new LinkedHashMap<>(32);
//         query.put("aid", config.getAid());
//         query.put("app_name", config.getAppName());
//         query.put("region", config.getRegion());
//         query.put("geo_region", config.getGeoRegion());
//         query.put("os_region", config.getOsRegion());
//         query.put("sim_region", config.getSimRegion());
//         query.put("device_id", config.getDeviceId());
//         query.put("cdid", config.getCdid());
//         query.put("iid", config.getIid());
//         query.put("version_name", config.getVersionName());
//         query.put("version_code", config.getVersionCode());
//         query.put("channel", config.getChannel());
//         query.put("build_mode", config.getBuildMode());
//         query.put("network_carrier", config.getNetworkCarrier());
//         query.put("ac", config.getAc());
//         query.put("tz_name", config.getTzName());
//         query.put("resolution", config.getResolution());
//         query.put("device_platform", config.getDevicePlatform());
//         query.put("device_type", config.getDeviceType());
//         query.put("os_version", config.getOsVersion());
//         query.put("fp", config.getDeviceId());
//         if (cursor != null) {
//             query.put("cursor", String.valueOf(cursor));
//         }
//         if (count != null) {
//             query.put("count", String.valueOf(count));
//         }
//         return query;
//     }

//     /**
//      * 构造 PC 端固定请求头
//      * <p>
//      * 照抄 qishui-api 的 transport.ts：官方 pc 请求只带
//      * {@code user-agent}、{@code accept}、{@code x-luna-is-local-user} 三个头。
//      * </p>
//      * <p>
//      * 注意：<b>不再发送 X-Helios / X-Medusa</b>。这两个是随时间轮换的动态签名，
//      * 配置文件里那组是从旧客户端抄来的静态值，早已过期；带上反而会被网关判成异常签名。
//      * 参考实现（qishui-api / qishui-api-main）都不发这两个头。
//      * </p>
//      * <p>
//      * 另注意：这里<b>不能</b>手动设置 Accept-Encoding。OkHttp 只有在调用方未设置
//      * Accept-Encoding 时才会自己补上 gzip 并透明解压；一旦手动设置，响应体会以
//      * gzip 原始字节返回，导致 JSON 解析失败。
//      * </p>
//      */
//     public static Map<String, String> pcHeaders(QishuiConfig config) {
//         Map<String, String> headers = new LinkedHashMap<>(16);
//         headers.put("User-Agent", config.getUserAgent());
//         headers.put("Accept", "application/json");
//         headers.put("X-Luna-Background-Type", config.getBackgroundType());
//         headers.put("X-Luna-Is-Background-Req", config.getIsBackgroundReq());
//         headers.put("X-Luna-Is-Local-User", config.getIsLocalUser());
//         return headers;
//     }

//     /**
//      * 浏览器风格请求头（passport 扫码接口与分享页使用）
//      */
//     public static Map<String, String> webHeaders() {
//         Map<String, String> headers = new LinkedHashMap<>(8);
//         headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
//                 + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
//         headers.put("Accept", "application/json, text/plain, */*");
//         headers.put("Accept-Language", "zh-CN,zh;q=0.9");
//         return headers;
//     }

//     /**
//      * 获取登录 Cookie 头（优先 sessionid）
//      *
//      * @return Cookie 串；未登录返回空串
//      */
//     public static String cookieHeader() {
//         // 统一使用短信登录写入的 App sessionid（搜索 / 详情 / media_v2 共用同一个 sessionid）
//         String appSessionid = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID);
//         if (StringUtils.isNotBlank(appSessionid)) {
//             return "sessionid=" + appSessionid.trim() + ";";
//         }
//         String sessionid = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_SESSIONID);
//         if (StringUtils.isNotBlank(sessionid)) {
//             return "sessionid=" + sessionid.trim() + ";";
//         }
//         String cookie = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_COOKIE);
//         return StringUtils.isBlank(cookie) ? "" : cookie.trim();
//     }

//     /**
//      * 是否已登录
//      */
//     public static boolean hasLogin() {
//         String appSessionid = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID);
//         if (StringUtils.isNotBlank(appSessionid)) {
//             return true;
//         }
//         String sessionid = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_SESSIONID);
//         return StringUtils.isNotBlank(sessionid) || StringUtils.isNotBlank(cookieHeader());
//     }

//     /**
//      * 把登录 sessionid 同步进 OkHttp 的 CookieJar
//      * <p>
//      * 关键：OkHttp 的 BridgeInterceptor 在 CookieJar 有该 host 的 Cookie 时会<b>整体覆盖</b>
//      * 请求里手动添加的 Cookie 头。汽水 passport 下发 csrf/region 等 Cookie 后，jar 里就有
//      * api.qishui.com 的记录，若不把 sessionid 同步进去，登录态请求会被覆盖成未登录。
//      * </p>
//      *
//      * @param sessionid 登录 sessionid
//      */
//     public static void syncSessionToCookieJar(String sessionid) {
//         if (StringUtils.isBlank(sessionid)) {
//             return;
//         }
//         try {
//             HttpUrl url = HttpUrl.parse("https://api.qishui.com");
//             if (url == null) {
//                 return;
//             }
//             Map<String, List<Cookie>> store = OkHttpUtils.getAllCookies();
//             List<Cookie> cookies = new ArrayList<>(store.getOrDefault(url.host(), new ArrayList<>()));
//             cookies.removeIf(cookie -> cookie == null || "sessionid".equals(cookie.name()));
//             Cookie sessionCookie = Cookie.parse(url, "sessionid=" + sessionid.trim() + "; path=/; domain=qishui.com");
//             if (sessionCookie != null) {
//                 cookies.add(sessionCookie);
//             }
//             store.put(url.host(), cookies);
//         } catch (Exception e) {
//             log.warn("汽水音乐登录态写入 CookieJar 失败: {}", e.getMessage());
//         }
//     }

//     // ------------------------------------------------------------------ 请求

//     /**
//      * GET 相对路径（自动拼接 pcApi）
//      *
//      * @param config 配置
//      * @param path   相对路径，例如 /luna/pc/search/track
//      * @param query  查询参数（可为 null）
//      * @return JSON；失败返回 null
//      */
//     public static JSONObject get(QishuiConfig config, String path, Map<String, String> query) {
//         return getAbsolute(config, config.fullUrl(path), query);
//     }

//     /**
//      * GET 绝对地址（例如汽水返回的 url_player_info 完整地址）
//      *
//      * @param config 配置
//      * @param url    完整 URL
//      * @param query  查询参数（可为 null）
//      * @return JSON；失败返回 null
//      */
//     public static JSONObject getAbsolute(QishuiConfig config, String url, Map<String, String> query) {
//         if (StringUtils.isBlank(url)) {
//             return null;
//         }
//         OkHttpUtils builder = OkHttpUtils.builder()
//                 .url(url)
//                 .addHeader(pcHeaders(config));
//         String cookie = cookieHeader();
//         if (StringUtils.isNotBlank(cookie)) {
//             builder.addHeader("Cookie", cookie);
//         }
//         if (query != null && !query.isEmpty()) {
//             builder.addParam(query);
//         }
//         String body = builder.get().sync();
//         return parse(body, "GET " + url);
//     }

//     /**
//      * GET 原始文本（分享页 HTML）
//      * <p>
//      * 分享页返回的是 HTML，不能当 JSON 解析；这里只做「请求是否成功」的判定。
//      * </p>
//      *
//      * @param config 配置
//      * @param url    完整 URL
//      * @param query  查询参数（可为 null）
//      * @return HTML 文本；失败返回 null
//      */
//     public static String getTextAbsolute(QishuiConfig config, String url, Map<String, String> query) {
//         if (StringUtils.isBlank(url)) {
//             return null;
//         }
//         OkHttpUtils builder = OkHttpUtils.builder()
//                 .url(url)
//                 .addHeader(webHeaders());
//         if (query != null && !query.isEmpty()) {
//             builder.addParam(query);
//         }
//         String body = builder.get().sync();
//         if (isFailed(body)) {
//             log.warn("汽水音乐分享页请求失败[{}]: {}", url, StringUtils.isBlank(body) ? "空响应" : body);
//             return null;
//         }
//         return body;
//     }

//     /**
//      * POST JSON（相对路径）
//      *
//      * @param config 配置
//      * @param path   相对路径
//      * @param query  查询参数
//      * @param body   请求体
//      * @return JSON；失败返回 null
//      */
//     public static JSONObject postJson(QishuiConfig config, String path, Map<String, String> query, JSONObject body) {
//         OkHttpUtils builder = OkHttpUtils.builder()
//                 .url(withQuery(config.fullUrl(path), query))
//                 .addHeader(pcHeaders(config));
//         String cookie = cookieHeader();
//         if (StringUtils.isNotBlank(cookie)) {
//             builder.addHeader("Cookie", cookie);
//         }
//         String result = builder.post(true, body == null ? new JSONObject() : body).sync();
//         return parse(result, "POST " + path);
//     }

//     /**
//      * POST JSON（绝对地址）
//      */
//     public static JSONObject postJsonAbsolute(QishuiConfig config, String url,
//                                               Map<String, String> query, JSONObject body) {
//         if (StringUtils.isBlank(url)) {
//             return null;
//         }
//         OkHttpUtils builder = OkHttpUtils.builder()
//                 .url(withQuery(url, query))
//                 .addHeader(pcHeaders(config));
//         String cookie = cookieHeader();
//         if (StringUtils.isNotBlank(cookie)) {
//             builder.addHeader("Cookie", cookie);
//         }
//         String result = builder.post(true, body == null ? new JSONObject() : body).sync();
//         return parse(result, "POST " + url);
//     }

//     /**
//      * POST 表单（passport 等接口），需要读取响应头 Set-Cookie
//      *
//      * @param config  配置
//      * @param path    相对路径
//      * @param query   查询参数（注意：OkHttpUtils 的 post 不会拼接 paramMap，这里手动拼到 URL）
//      * @param form    表单参数
//      * @param headers 额外请求头（例如首次二维码下发的 Cookie）
//      * @return 原始响应；请求异常返回 null
//      */
//     public static HttpResponse postForm(QishuiConfig config, String path, Map<String, String> query,
//                                         Map<String, String> form, Map<String, String> headers) {
//         Map<String, String> allHeaders = new LinkedHashMap<>(webHeaders());
//         if (headers != null && !headers.isEmpty()) {
//             allHeaders.putAll(headers);
//         }
//         OkHttpUtils builder = OkHttpUtils.builder()
//                 .url(withQuery(config.fullUrl(path), query))
//                 .addHeader(allHeaders);
//         if (form != null && !form.isEmpty()) {
//             builder.addParam(form);
//         }
//         return readResponse(builder.post(false).syncReturnResponse(), "POST " + path);
//     }

//     /**
//      * 扫码轮询专用的 POST 表单请求：<b>不跟随重定向</b>
//      * <p>
//      * 确认登录后 passport 的 check_qrconnect 往往直接 302 跳到 {@code next}（一个纯 API 域名），
//      * 全局 client 默认跟随重定向，跟过去之后中间响应的 Set-Cookie（sessionid）就丢了，
//      * 表现为轮询永远拿不到状态。这里用独立 client 取原始 302 响应，从 Set-Cookie 里取 sessionid。
//      * </p>
//      * <p>注意：{@code OkHttpUtils.builder(false)} 无效（内部复用全局单例），所以这里自己建 client。</p>
//      */
//     public static HttpResponse postFormNoRedirect(QishuiConfig config, String path, Map<String, String> query,
//                                                   Map<String, String> form, Map<String, String> headers) {
//         Map<String, String> allHeaders = new LinkedHashMap<>(webHeaders());
//         if (headers != null && !headers.isEmpty()) {
//             allHeaders.putAll(headers);
//         }
//         okhttp3.FormBody.Builder formBody = new okhttp3.FormBody.Builder();
//         if (form != null && !form.isEmpty()) {
//             form.forEach(formBody::add);
//         }
//         okhttp3.Request.Builder request = new okhttp3.Request.Builder()
//                 .url(withQuery(config.fullUrl(path), query))
//                 .post(formBody.build());
//         allHeaders.forEach(request::addHeader);
//         try (Response response = qrPollClient().newCall(request.build()).execute()) {
//             return readResponse(response, "POST " + path);
//         } catch (Exception e) {
//             log.warn("汽水音乐扫码轮询请求异常[{}]: {}", path, e.toString());
//             return null;
//         }
//     }

//     /**
//      * 扫码轮询专用 client：复用全局 client 的 CookieJar / 拦截器，仅关闭重定向
//      */
//     private static okhttp3.OkHttpClient qrPollClient() {
//         if (qrPollClient == null) {
//             synchronized (QishuiRequestUtil.class) {
//                 if (qrPollClient == null) {
//                     qrPollClient = OkHttpUtils.getOkHttpClient().newBuilder()
//                             .followRedirects(false)
//                             .followSslRedirects(false)
//                             .build();
//                 }
//             }
//         }
//         return qrPollClient;
//     }

//     /**
//      * GET 原始响应（需要读取响应头时使用，例如二维码接口的 Set-Cookie）
//      *
//      * @param config  配置
//      * @param path    相对路径
//      * @param query   查询参数
//      * @param headers 额外请求头
//      */
//     public static HttpResponse getRaw(QishuiConfig config, String path, Map<String, String> query,
//                                       Map<String, String> headers) {
//         Map<String, String> allHeaders = new LinkedHashMap<>(webHeaders());
//         if (headers != null && !headers.isEmpty()) {
//             allHeaders.putAll(headers);
//         }
//         OkHttpUtils builder = OkHttpUtils.builder()
//                 .url(config.fullUrl(path))
//                 .addHeader(allHeaders);
//         if (query != null && !query.isEmpty()) {
//             builder.addParam(query);
//         }
//         return readResponse(builder.get().syncReturnResponse(), "GET " + path);
//     }

//     /**
//      * 读取 OkHttp 原始响应（状态码 + 响应体 + Set-Cookie）
//      */
//     private static HttpResponse readResponse(Response response, String action) {
//         if (response == null) {
//             log.warn("汽水音乐请求异常[{}]", action);
//             return null;
//         }
//         try {
//             HttpResponse result = new HttpResponse();
//             result.setCode(response.code());
//             result.setSetCookies(new ArrayList<>(response.headers("Set-Cookie")));
//             if (response.body() != null) {
//                 result.setBody(response.body().string());
//             }
//             return result;
//         } catch (Exception e) {
//             log.warn("汽水音乐响应读取失败[{}]: {}", action, e.getMessage());
//             return null;
//         } finally {
//             response.close();
//         }
//     }

//     // ------------------------------------------------------------------ 分享页解析

//     /**
//      * 请求分享页并提取 _ROUTER_DATA
//      *
//      * @param config 配置
//      * @param path   分享页路径（相对 musicShareHost）
//      * @param query  查询参数
//      * @return _ROUTER_DATA；失败返回 null
//      */
//     public static JSONObject shareRouterData(QishuiConfig config, String path, Map<String, String> query) {
//         String html = getTextAbsolute(config, config.shareUrl(path), query);
//         if (StringUtils.isBlank(html)) {
//             return null;
//         }
//         JSONObject routerData = extractRouterData(html);
//         if (routerData == null) {
//             log.warn("汽水音乐分享页未解析到 _ROUTER_DATA，path={}", path);
//         }
//         return routerData;
//     }

//     /**
//      * 从分享页 HTML 中提取 _ROUTER_DATA 内联 JSON
//      * <p>
//      * 页面结构形如 {@code _ROUTER_DATA = {...};}，这里按大括号配对截取，
//      * 避免正则贪婪匹配把后面的脚本一起吞掉（字符串内的括号需要跳过）。
//      * </p>
//      *
//      * @param html 分享页 HTML
//      * @return 解析后的 JSON；失败返回 null
//      */
//     public static JSONObject extractRouterData(String html) {
//         if (StringUtils.isBlank(html)) {
//             return null;
//         }
//         int markerIndex = html.indexOf(ROUTER_DATA_MARKER);
//         if (markerIndex < 0) {
//             return null;
//         }
//         int start = html.indexOf('{', markerIndex);
//         if (start < 0) {
//             return null;
//         }
//         String jsonText = extractBalancedJson(html, start);
//         if (StringUtils.isBlank(jsonText)) {
//             return null;
//         }
//         try {
//             return JSONObject.parseObject(jsonText);
//         } catch (Exception e) {
//             log.warn("汽水音乐分享页 _ROUTER_DATA 解析失败: {}", e.getMessage());
//             return null;
//         }
//     }

//     /**
//      * 按大括号配对截取 JSON 字面量
//      */
//     private static String extractBalancedJson(String text, int startIndex) {
//         int depth = 0;
//         boolean inString = false;
//         boolean escaped = false;
//         for (int i = startIndex; i < text.length(); i++) {
//             char c = text.charAt(i);
//             if (inString) {
//                 if (escaped) {
//                     escaped = false;
//                 } else if (c == '\\') {
//                     escaped = true;
//                 } else if (c == '"') {
//                     inString = false;
//                 }
//                 continue;
//             }
//             if (c == '"') {
//                 inString = true;
//             } else if (c == '{') {
//                 depth++;
//             } else if (c == '}') {
//                 depth--;
//                 if (depth == 0) {
//                     return text.substring(startIndex, i + 1);
//                 }
//             }
//         }
//         return "";
//     }

//     /**
//      * 从 _ROUTER_DATA 中取指定页面的数据（loaderData.xxx_page）
//      *
//      * @param routerData _ROUTER_DATA
//      * @param pageKeys   页面 key，按顺序尝试（例如 album_page / track_page）
//      * @return 页面数据；未命中返回 null
//      */
//     public static JSONObject loaderPage(JSONObject routerData, String... pageKeys) {
//         if (routerData == null || pageKeys == null) {
//             return null;
//         }
//         JSONObject loaderData = routerData.getJSONObject("loaderData");
//         if (loaderData == null) {
//             return null;
//         }
//         for (String key : pageKeys) {
//             JSONObject page = loaderData.getJSONObject(key);
//             if (page != null) {
//                 return page;
//             }
//         }
//         return null;
//     }

//     // ------------------------------------------------------------------ 通用解析辅助

//     /**
//      * 判断响应体是否是失败结果
//      */
//     public static boolean isFailed(String body) {
//         return StringUtils.isBlank(body) || body.startsWith(FAIL_PREFIX);
//     }

//     /**
//      * 从 Set-Cookie 列表中提取指定 Cookie 值
//      *
//      * @param setCookies 响应头 Set-Cookie 列表
//      * @param name       cookie 名（例如 sessionid）
//      * @return cookie 值；未找到返回 null
//      */
//     public static String extractCookie(List<String> setCookies, String name) {
//         if (setCookies == null || setCookies.isEmpty() || StringUtils.isBlank(name)) {
//             return null;
//         }
//         String prefix = name + "=";
//         for (String cookie : setCookies) {
//             if (StringUtils.isBlank(cookie)) {
//                 continue;
//             }
//             for (String part : cookie.split("[;,]")) {
//                 String item = part.trim();
//                 if (item.startsWith(prefix)) {
//                     String value = item.substring(prefix.length()).trim();
//                     if (StringUtils.isNotBlank(value)) {
//                         return value;
//                     }
//                 }
//             }
//         }
//         return null;
//     }

//     /**
//      * 把 Set-Cookie 列表压成请求用 Cookie 头
//      */
//     public static String toCookieHeader(List<String> setCookies) {
//         if (setCookies == null || setCookies.isEmpty()) {
//             return "";
//         }
//         StringBuilder builder = new StringBuilder();
//         for (String cookie : setCookies) {
//             if (StringUtils.isBlank(cookie)) {
//                 continue;
//             }
//             String kv = cookie.split(";")[0].trim();
//             if (kv.isEmpty()) {
//                 continue;
//             }
//             if (builder.length() > 0) {
//                 builder.append("; ");
//             }
//             builder.append(kv);
//         }
//         return builder.toString();
//     }

//     /**
//      * 把查询参数拼到 URL 上（OkHttpUtils 的 post 系列不会处理 paramMap）
//      *
//      * @param url   原始 URL
//      * @param query 查询参数
//      * @return 带 query 的 URL
//      */
//     public static String withQuery(String url, Map<String, String> query) {
//         if (StringUtils.isBlank(url) || query == null || query.isEmpty()) {
//             return url;
//         }
//         StringBuilder builder = new StringBuilder(url);
//         builder.append(url.contains("?") ? "&" : "?");
//         boolean first = true;
//         for (Map.Entry<String, String> entry : query.entrySet()) {
//             if (entry.getKey() == null) {
//                 continue;
//             }
//             if (!first) {
//                 builder.append('&');
//             }
//             builder.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
//             first = false;
//         }
//         if (first) {
//             //所有 key 都为空，去掉多余的分隔符
//             builder.setLength(url.length());
//         }
//         return builder.toString();
//     }

//     /**
//      * URL 编码（UTF-8）
//      */
//     private static String encode(String value) {
//         if (value == null) {
//             return "";
//         }
//         try {
//             return URLEncoder.encode(value, "UTF-8");
//         } catch (UnsupportedEncodingException e) {
//             return value;
//         }
//     }

//     /**
//      * 安全取第一个非空字符串
//      */
//     public static String firstNonBlank(String... values) {
//         if (values == null) {
//             return "";
//         }
//         for (String value : values) {
//             if (StringUtils.isNotBlank(value)) {
//                 return value;
//             }
//         }
//         return "";
//     }

//     /**
//      * 取 JSON 中的字符串，兼容 String / Number
//      */
//     public static String getString(JSONObject json, String key) {
//         if (json == null || StringUtils.isBlank(key)) {
//             return "";
//         }
//         Object value = json.get(key);
//         return value == null ? "" : String.valueOf(value);
//     }

//     /**
//      * 图片地址解析（对齐 qishui-api normalizers.pickUrl）
//      * <p>
//      * 若节点含 urls 数组，则取 urls[0] + uri；否则取 url / uri / template。
//      * </p>
//      */
//     public static String pickUrl(JSONObject node) {
//         if (node == null) {
//             return "";
//         }
//         JSONArray urls = node.getJSONArray("urls");
//         if (urls != null && !urls.isEmpty()) {
//             String base = urls.getString(0);
//             if (StringUtils.isNotBlank(base)) {
//                 return base + firstNonBlank(node.getString("uri"));
//             }
//         }
//         return firstNonBlank(node.getString("url"), node.getString("uri"), node.getString("template"));
//     }

//     /**
//      * 解析专辑封面地址
//      * <p>
//      * 汽水的封面形如 album.url_cover.urls[0] + album.url_cover.uri，
//      * musicdl soda.py 会再追加 "~c5_500x500.jpg" 取 500x500 缩略图，
//      * 这里仅在地址不含处理参数（? 或 ~）时追加，避免破坏已带参数的地址。
//      * </p>
//      */
//     public static String parseCover(JSONObject album) {
//         if (album == null) {
//             return "";
//         }
//         JSONObject cover = album.getJSONObject("url_cover");
//         if (cover == null) {
//             cover = album.getJSONObject("urlCover");
//         }
//         if (cover == null) {
//             cover = album.getJSONObject("cover_url");
//         }
//         String url = pickUrl(cover);
//         if (StringUtils.isBlank(url)) {
//             //兜底：专辑节点自身可能直接带 URL
//             url = firstNonBlank(album.getString("url"), album.getString("cover"), album.getString("image"));
//         }
//         if (StringUtils.isNotBlank(url) && !url.contains("~") && !url.contains("?")) {
//             url = url + "~c5_500x500.jpg";
//         }
//         return url;
//     }

//     /**
//      * 解析歌单/专辑节点封面（对齐 qishui-api normalizePlaylist，不做尺寸后缀处理）
//      */
//     public static String parsePlaylistCover(JSONObject playlist) {
//         if (playlist == null) {
//             return "";
//         }
//         String url = pickUrl(playlist.getJSONObject("url_cover"));
//         if (StringUtils.isBlank(url)) {
//             url = pickUrl(playlist.getJSONObject("cover"));
//         }
//         if (StringUtils.isBlank(url)) {
//             url = pickUrl(playlist.getJSONObject("cover_url"));
//         }
//         if (StringUtils.isBlank(url)) {
//             url = firstNonBlank(playlist.getString("cover_url"), playlist.getString("cover"));
//         }
//         return url;
//     }

//     /**
//      * 从 track 中解析封面
//      */
//     public static String parseCoverFromTrack(JSONObject track) {
//         if (track == null) {
//             return "";
//         }
//         String cover = parseCover(track.getJSONObject("album"));
//         if (StringUtils.isNotBlank(cover)) {
//             return cover;
//         }
//         return firstNonBlank(track.getString("cover"), track.getString("url_cover"));
//     }

//     /**
//      * 解析歌手名称列表
//      */
//     public static List<String> artistNames(JSONArray artists) {
//         List<String> names = new ArrayList<>();
//         if (artists == null) {
//             return names;
//         }
//         for (int i = 0; i < artists.size(); i++) {
//             JSONObject artist = artists.getJSONObject(i);
//             if (artist == null) {
//                 continue;
//             }
//             String name = firstNonBlank(artist.getString("name"),
//                     artist.getString("simple_display_name"),
//                     artist.getString("simpleDisplayName"));
//             if (StringUtils.isBlank(name)) {
//                 JSONObject userInfo = firstUserInfo(artist);
//                 if (userInfo != null) {
//                     name = firstNonBlank(userInfo.getString("nickname"), userInfo.getString("name"));
//                 }
//             }
//             if (StringUtils.isNotBlank(name)) {
//                 names.add(name);
//             }
//         }
//         return names;
//     }

//     /**
//      * 解析歌手 id 列表
//      */
//     public static List<String> artistIds(JSONArray artists) {
//         List<String> ids = new ArrayList<>();
//         if (artists == null) {
//             return ids;
//         }
//         for (int i = 0; i < artists.size(); i++) {
//             JSONObject artist = artists.getJSONObject(i);
//             if (artist == null) {
//                 continue;
//             }
//             String id = firstNonBlank(artist.getString("id"), artist.getString("artist_id"));
//             if (StringUtils.isBlank(id)) {
//                 JSONObject userInfo = firstUserInfo(artist);
//                 if (userInfo != null) {
//                     id = firstNonBlank(userInfo.getString("id"), userInfo.getString("uid"));
//                 }
//             }
//             if (StringUtils.isNotBlank(id)) {
//                 ids.add(id);
//             }
//         }
//         return ids;
//     }

//     /**
//      * 取 artist 节点中的 user_info
//      */
//     public static JSONObject firstUserInfo(JSONObject artist) {
//         if (artist == null) {
//             return null;
//         }
//         JSONObject userInfo = artist.getJSONObject("user_info");
//         if (userInfo == null) {
//             userInfo = artist.getJSONObject("userInfo");
//         }
//         return userInfo;
//     }

//     /**
//      * 从 artist 节点解析头像（对齐 qishui-api normalizers.normalizeArtist）
//      * <p>
//      * artist.url_avatar 优先，其次 user_info.medium_avatar_url / thumb_avatar_url
//      * </p>
//      */
//     public static String parseArtistAvatar(JSONObject artist) {
//         if (artist == null) {
//             return "";
//         }
//         JSONObject userInfo = firstUserInfo(artist);
//         String avatar = pickUrl(artist.getJSONObject("url_avatar"));
//         if (StringUtils.isBlank(avatar) && userInfo != null) {
//             avatar = firstNonBlank(
//                     pickUrl(userInfo.getJSONObject("medium_avatar_url")),
//                     pickUrl(userInfo.getJSONObject("thumb_avatar_url")),
//                     userInfo.getString("medium_avatar_url"),
//                     userInfo.getString("thumb_avatar_url"),
//                     userInfo.getString("avatar_url"));
//         }
//         if (StringUtils.isBlank(avatar)) {
//             avatar = firstNonBlank(artist.getString("avatar_url"), artist.getString("avatarUrl"));
//         }
//         return avatar;
//     }

//     /**
//      * 统一 JSON 解析（失败与异常都收敛为 null）
//      */
//     private static JSONObject parse(String body, String action) {
//         if (isFailed(body)) {
//             log.warn("汽水音乐请求失败[{}]: {}", action, StringUtils.isBlank(body) ? "空响应" : body);
//             return null;
//         }
//         try {
//             JSONObject json = JSONObject.parseObject(body);
//             if (json == null) {
//                 log.warn("汽水音乐响应解析为空[{}]", action);
//             }
//             return json;
//         } catch (Exception e) {
//             log.warn("汽水音乐响应解析异常[{}]: {}", action, e.getMessage());
//             return null;
//         }
//     }

//     /**
//      * 原始响应
//      */
//     @Data
//     public static class HttpResponse {
//         /**
//          * HTTP 状态码，-1 表示请求异常
//          */
//         private int code = -1;
//         /**
//          * 响应体
//          */
//         private String body;
//         /**
//          * Set-Cookie 列表
//          */
//         private List<String> setCookies = new ArrayList<>();

//         /**
//          * 响应体转 JSON
//          */
//         public JSONObject json() {
//             if (isFailed(body)) {
//                 return null;
//             }
//             try {
//                 return JSONObject.parseObject(body);
//             } catch (Exception e) {
//                 return null;
//             }
//         }
//     }
// }
