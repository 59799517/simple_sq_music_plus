//package com.sqmusicplus.v3.plug.qishui.util;
//
//import com.alibaba.fastjson2.JSONArray;
//import com.alibaba.fastjson2.JSONObject;
//import com.sqmusicplus.v3.base.enums.SetConfigEnum;
//import com.sqmusicplus.v3.config.SqConfigCache;
//import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
//import com.sqmusicplus.v3.utils.OkHttpUtils;
//import com.sqmusicplus.v3.utils.StringUtils;
//import lombok.Data;
//import lombok.extern.slf4j.Slf4j;
//import okhttp3.Response;
//
//import java.io.UnsupportedEncodingException;
//import java.net.URLEncoder;
//import java.util.ArrayList;
//import java.util.LinkedHashMap;
//import java.util.List;
//import java.util.Map;
//
///**
// * @Classname QishuiRequestUtil
// * @Description 汽水音乐请求工具
// * <p>
// * 所有请求统一走 {@link OkHttpUtils}；固定 query 与固定请求头（含 X-Helios / X-Medusa 加密参数）
// * 集中在此构造，取值全部来自 {@link QishuiConfig}（application-qishui.yml）。
// * </p>
// * <p>
// * 由于 OkHttpUtils.sync() 失败时返回 "请求失败：xxx" 字符串而不抛异常，
// * 这里统一收敛失败判断，业务层只会拿到「解析成功的 JSONObject」或 null。
// * </p>
// * @Version 1.0.0
// * @Date 2026/9/18
// * @Created by SQ
// */
//@Slf4j
//public class QishuiRequestUtil {
//
//    private static final String FAIL_PREFIX = "请求失败";
//
//    private QishuiRequestUtil() {
//    }
//
//    // ------------------------------------------------------------------ query / header
//
//    /**
//     * 构造 /luna/pc/** 的固定 query
//     *
//     * @param config 插件配置
//     * @param cursor 分页偏移（可为 null）
//     * @param count  每页条数（可为 null）
//     */
//    public static Map<String, String> pcQuery(QishuiConfig config, Long cursor, Integer count) {
//        Map<String, String> query = new LinkedHashMap<>(32);
//        query.put("aid", config.getAid());
//        query.put("app_name", config.getAppName());
//        query.put("region", config.getRegion());
//        query.put("geo_region", config.getGeoRegion());
//        query.put("os_region", config.getOsRegion());
//        query.put("sim_region", config.getSimRegion());
//        query.put("device_id", config.getDeviceId());
//        query.put("cdid", config.getCdid());
//        query.put("iid", config.getIid());
//        query.put("version_name", config.getVersionName());
//        query.put("version_code", config.getVersionCode());
//        query.put("channel", config.getChannel());
//        query.put("build_mode", config.getBuildMode());
//        query.put("network_carrier", config.getNetworkCarrier());
//        query.put("ac", config.getAc());
//        query.put("tz_name", config.getTzName());
//        query.put("resolution", config.getResolution());
//        query.put("device_platform", config.getDevicePlatform());
//        query.put("device_type", config.getDeviceType());
//        query.put("os_version", config.getOsVersion());
//        query.put("fp", config.getDeviceId());
//        if (cursor != null) {
//            query.put("cursor", String.valueOf(cursor));
//        }
//        if (count != null) {
//            query.put("count", String.valueOf(count));
//        }
//        return query;
//    }
//
//    /**
//     * 构造 PC 端固定请求头（含加密参数 X-Helios / X-Medusa）
//     * <p>
//     * 注意：这里<b>不能</b>手动设置 Accept-Encoding。OkHttp 只有在调用方未设置
//     * Accept-Encoding 时才会自己补上 gzip 并透明解压；一旦手动设置，响应体会以
//     * gzip 原始字节返回，导致 JSON 解析失败。
//     * </p>
//     */
//    public static Map<String, String> pcHeaders(QishuiConfig config) {
//        Map<String, String> headers = new LinkedHashMap<>(16);
//        headers.put("User-Agent", config.getUserAgent());
//        headers.put("Content-Type", "application/json; charset=utf-8");
//        headers.put("X-Luna-Background-Type", config.getBackgroundType());
//        headers.put("X-Luna-Is-Background-Req", config.getIsBackgroundReq());
//        headers.put("X-Luna-Is-Local-User", config.getIsLocalUser());
//        if (StringUtils.isNotBlank(config.getXHelios())) {
//            headers.put("X-Helios", config.getXHelios());
//        }
//        if (StringUtils.isNotBlank(config.getXMedusa())) {
//            headers.put("X-Medusa", config.getXMedusa());
//        }
//        return headers;
//    }
//
//    /**
//     * 浏览器风格请求头（passport 扫码接口使用）
//     */
//    public static Map<String, String> webHeaders(QishuiConfig config) {
//        Map<String, String> headers = new LinkedHashMap<>(8);
//        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
//                + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
//        headers.put("Accept", "application/json, text/plain, */*");
//        return headers;
//    }
//
//    /**
//     * 获取登录 Cookie 头（优先 sessionid）
//     *
//     * @return Cookie 串；未登录返回空串
//     */
//    public static String cookieHeader() {
//        String sessionid = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_SESSIONID);
//        if (StringUtils.isNotBlank(sessionid)) {
//            return "sessionid=" + sessionid.trim() + ";";
//        }
//        String cookie = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_COOKIE);
//        return StringUtils.isBlank(cookie) ? "" : cookie.trim();
//    }
//
//    /**
//     * 是否已登录
//     */
//    public static boolean hasLogin() {
//        return StringUtils.isNotBlank(cookieHeader());
//    }
//
//    // ------------------------------------------------------------------ 请求
//
//    /**
//     * GET 相对路径（自动拼接 pcApi）
//     *
//     * @param config 配置
//     * @param path   相对路径，例如 /luna/pc/search/track
//     * @param query  查询参数（可为 null）
//     * @return JSON；失败返回 null
//     */
//    public static JSONObject get(QishuiConfig config, String path, Map<String, String> query) {
//        return getAbsolute(config, config.fullUrl(path), query);
//    }
//
//    /**
//     * GET 绝对地址（例如汽水返回的 url_player_info 完整地址）
//     *
//     * @param config 配置
//     * @param url    完整 URL
//     * @param query  查询参数（可为 null）
//     * @return JSON；失败返回 null
//     */
//    public static JSONObject getAbsolute(QishuiConfig config, String url, Map<String, String> query) {
//        if (StringUtils.isBlank(url)) {
//            return null;
//        }
//        OkHttpUtils builder = OkHttpUtils.builder()
//                .url(url)
//                .addHeader(pcHeaders(config));
//        String cookie = cookieHeader();
//        if (StringUtils.isNotBlank(cookie)) {
//            builder.addHeader("Cookie", cookie);
//        }
//        if (query != null && !query.isEmpty()) {
//            builder.addParam(query);
//        }
//        String body = builder.get().sync();
//        return parse(body, "GET " + url);
//    }
//
//    /**
//     * POST JSON（相对路径）
//     *
//     * @param config 配置
//     * @param path   相对路径
//     * @param query  查询参数
//     * @param body   请求体
//     * @return JSON；失败返回 null
//     */
//    public static JSONObject postJson(QishuiConfig config, String path, Map<String, String> query, JSONObject body) {
//        OkHttpUtils builder = OkHttpUtils.builder()
//                .url(withQuery(config.fullUrl(path), query))
//                .addHeader(pcHeaders(config));
//        String cookie = cookieHeader();
//        if (StringUtils.isNotBlank(cookie)) {
//            builder.addHeader("Cookie", cookie);
//        }
//        String result = builder.post(true, body == null ? new JSONObject() : body).sync();
//        return parse(result, "POST " + path);
//    }
//
//    /**
//     * POST JSON（绝对地址）
//     */
//    public static JSONObject postJsonAbsolute(QishuiConfig config, String url,
//                                             Map<String, String> query, JSONObject body) {
//        if (StringUtils.isBlank(url)) {
//            return null;
//        }
//        OkHttpUtils builder = OkHttpUtils.builder()
//                .url(withQuery(url, query))
//                .addHeader(pcHeaders(config));
//        String cookie = cookieHeader();
//        if (StringUtils.isNotBlank(cookie)) {
//            builder.addHeader("Cookie", cookie);
//        }
//        String result = builder.post(true, body == null ? new JSONObject() : body).sync();
//        return parse(result, "POST " + url);
//    }
//
//    /**
//     * POST 表单（passport 等接口），需要读取响应头 Set-Cookie
//     *
//     * @param config  配置
//     * @param path    相对路径
//     * @param query   查询参数（注意：OkHttpUtils 的 post 不会拼接 paramMap，这里手动拼到 URL）
//     * @param form    表单参数
//     * @param headers 额外请求头（例如首次二维码下发的 Cookie）
//     * @return 原始响应；请求异常返回 null
//     */
//    public static HttpResponse postForm(QishuiConfig config, String path, Map<String, String> query,
//                                        Map<String, String> form, Map<String, String> headers) {
//        Map<String, String> allHeaders = new LinkedHashMap<>(webHeaders(config));
//        if (headers != null && !headers.isEmpty()) {
//            allHeaders.putAll(headers);
//        }
//        OkHttpUtils builder = OkHttpUtils.builder()
//                .url(withQuery(config.fullUrl(path), query))
//                .addHeader(allHeaders);
//        if (form != null && !form.isEmpty()) {
//            builder.addParam(form);
//        }
//        Response response = builder.post(false).syncReturnResponse();
//        if (response == null) {
//            return null;
//        }
//        try {
//            HttpResponse result = new HttpResponse();
//            result.setCode(response.code());
//            result.setSetCookies(new ArrayList<>(response.headers("Set-Cookie")));
//            if (response.body() != null) {
//                result.setBody(response.body().string());
//            }
//            return result;
//        } catch (Exception e) {
//            log.warn("汽水音乐表单请求响应读取失败: {}", e.getMessage());
//            return null;
//        } finally {
//            response.close();
//        }
//    }
//
//    /**
//     * GET 原始响应（需要读取响应头时使用）
//     *
//     * @param config  配置
//     * @param path    相对路径
//     * @param query   查询参数
//     * @param headers 额外请求头
//     */
//    public static HttpResponse getRaw(QishuiConfig config, String path, Map<String, String> query,
//                                      Map<String, String> headers) {
//        Map<String, String> allHeaders = new LinkedHashMap<>(webHeaders(config));
//        if (headers != null && !headers.isEmpty()) {
//            allHeaders.putAll(headers);
//        }
//        OkHttpUtils builder = OkHttpUtils.builder()
//                .url(config.fullUrl(path))
//                .addHeader(allHeaders);
//        if (query != null && !query.isEmpty()) {
//            builder.addParam(query);
//        }
//        Response response = builder.get().syncReturnResponse();
//        if (response == null) {
//            return null;
//        }
//        try {
//            HttpResponse result = new HttpResponse();
//            result.setCode(response.code());
//            result.setSetCookies(new ArrayList<>(response.headers("Set-Cookie")));
//            if (response.body() != null) {
//                result.setBody(response.body().string());
//            }
//            return result;
//        } catch (Exception e) {
//            log.warn("汽水音乐原始请求响应读取失败: {}", e.getMessage());
//            return null;
//        } finally {
//            response.close();
//        }
//    }
//
//    // ------------------------------------------------------------------ 通用解析辅助
//
//    /**
//     * 判断响应体是否是失败结果
//     */
//    public static boolean isFailed(String body) {
//        return StringUtils.isBlank(body) || body.startsWith(FAIL_PREFIX);
//    }
//
//    /**
//     * 从 Set-Cookie 列表中提取指定 Cookie 值
//     *
//     * @param setCookies 响应头 Set-Cookie 列表
//     * @param name       cookie 名（例如 sessionid）
//     * @return cookie 值；未找到返回 null
//     */
//    public static String extractCookie(List<String> setCookies, String name) {
//        if (setCookies == null || setCookies.isEmpty() || StringUtils.isBlank(name)) {
//            return null;
//        }
//        String prefix = name + "=";
//        for (String cookie : setCookies) {
//            if (StringUtils.isBlank(cookie)) {
//                continue;
//            }
//            for (String part : cookie.split("[;,]")) {
//                String item = part.trim();
//                if (item.startsWith(prefix)) {
//                    String value = item.substring(prefix.length()).trim();
//                    if (StringUtils.isNotBlank(value)) {
//                        return value;
//                    }
//                }
//            }
//        }
//        return null;
//    }
//
//    /**
//     * 把 Set-Cookie 列表压成请求用 Cookie 头
//     */
//    public static String toCookieHeader(List<String> setCookies) {
//        if (setCookies == null || setCookies.isEmpty()) {
//            return "";
//        }
//        StringBuilder builder = new StringBuilder();
//        for (String cookie : setCookies) {
//            if (StringUtils.isBlank(cookie)) {
//                continue;
//            }
//            String kv = cookie.split(";")[0].trim();
//            if (kv.isEmpty()) {
//                continue;
//            }
//            if (builder.length() > 0) {
//                builder.append("; ");
//            }
//            builder.append(kv);
//        }
//        return builder.toString();
//    }
//
//    /**
//     * 把查询参数拼到 URL 上（OkHttpUtils 的 post 系列不会处理 paramMap）
//     *
//     * @param url   原始 URL
//     * @param query 查询参数
//     * @return 带 query 的 URL
//     */
//    public static String withQuery(String url, Map<String, String> query) {
//        if (StringUtils.isBlank(url) || query == null || query.isEmpty()) {
//            return url;
//        }
//        StringBuilder builder = new StringBuilder(url);
//        builder.append(url.contains("?") ? "&" : "?");
//        boolean first = true;
//        for (Map.Entry<String, String> entry : query.entrySet()) {
//            if (entry.getKey() == null) {
//                continue;
//            }
//            if (!first) {
//                builder.append('&');
//            }
//            builder.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
//            first = false;
//        }
//        if (first) {
//            //所有 key 都为空，去掉多余的分隔符
//            builder.setLength(url.length());
//        }
//        return builder.toString();
//    }
//
//    /**
//     * URL 编码（UTF-8）
//     */
//    private static String encode(String value) {
//        if (value == null) {
//            return "";
//        }
//        try {
//            return URLEncoder.encode(value, "UTF-8");
//        } catch (UnsupportedEncodingException e) {
//            return value;
//        }
//    }
//
//    /**
//     * 安全取第一个非空字符串
//     */
//    public static String firstNonBlank(String... values) {
//        if (values == null) {
//            return "";
//        }
//        for (String value : values) {
//            if (StringUtils.isNotBlank(value)) {
//                return value;
//            }
//        }
//        return "";
//    }
//
//    /**
//     * 取 JSON 中的字符串，兼容 String / Number
//     */
//    public static String getString(JSONObject json, String key) {
//        if (json == null || StringUtils.isBlank(key)) {
//            return "";
//        }
//        Object value = json.get(key);
//        return value == null ? "" : String.valueOf(value);
//    }
//
//    /**
//     * 图片地址解析（对齐 qishui-api normalizers.pickUrl）
//     * <p>
//     * 若节点含 urls 数组，则取 urls[0] + uri；否则取 url / uri / template。
//     * </p>
//     */
//    public static String pickUrl(JSONObject node) {
//        if (node == null) {
//            return "";
//        }
//        JSONArray urls = node.getJSONArray("urls");
//        if (urls != null && !urls.isEmpty()) {
//            String base = urls.getString(0);
//            if (StringUtils.isNotBlank(base)) {
//                return base + firstNonBlank(node.getString("uri"));
//            }
//        }
//        return firstNonBlank(node.getString("url"), node.getString("uri"), node.getString("template"));
//    }
//
//    /**
//     * 解析专辑封面地址
//     * <p>
//     * 汽水的封面形如 album.url_cover.urls[0] + album.url_cover.uri，
//     * musicdl soda.py 会再追加 "~c5_500x500.jpg" 取 500x500 缩略图，
//     * 这里仅在地址不含处理参数（? 或 ~）时追加，避免破坏已带参数的地址。
//     * </p>
//     */
//    public static String parseCover(JSONObject album) {
//        if (album == null) {
//            return "";
//        }
//        JSONObject cover = album.getJSONObject("url_cover");
//        if (cover == null) {
//            cover = album.getJSONObject("urlCover");
//        }
//        if (cover == null) {
//            cover = album.getJSONObject("cover_url");
//        }
//        String url = pickUrl(cover);
//        if (StringUtils.isBlank(url)) {
//            //兜底：专辑节点自身可能直接带 URL
//            url = firstNonBlank(album.getString("url"), album.getString("cover"), album.getString("image"));
//        }
//        if (StringUtils.isNotBlank(url) && !url.contains("~") && !url.contains("?")) {
//            url = url + "~c5_500x500.jpg";
//        }
//        return url;
//    }
//
//    /**
//     * 解析歌单/专辑节点封面（对齐 qishui-api normalizePlaylist，不做尺寸后缀处理）
//     */
//    public static String parsePlaylistCover(JSONObject playlist) {
//        if (playlist == null) {
//            return "";
//        }
//        String url = pickUrl(playlist.getJSONObject("url_cover"));
//        if (StringUtils.isBlank(url)) {
//            url = pickUrl(playlist.getJSONObject("cover"));
//        }
//        if (StringUtils.isBlank(url)) {
//            url = pickUrl(playlist.getJSONObject("cover_url"));
//        }
//        if (StringUtils.isBlank(url)) {
//            url = firstNonBlank(playlist.getString("cover_url"), playlist.getString("cover"));
//        }
//        return url;
//    }
//
//    /**
//     * 从 track 中解析封面
//     */
//    public static String parseCoverFromTrack(JSONObject track) {
//        if (track == null) {
//            return "";
//        }
//        String cover = parseCover(track.getJSONObject("album"));
//        if (StringUtils.isNotBlank(cover)) {
//            return cover;
//        }
//        return firstNonBlank(track.getString("cover"), track.getString("url_cover"));
//    }
//
//    /**
//     * 解析歌手名称列表
//     */
//    public static List<String> artistNames(JSONArray artists) {
//        List<String> names = new ArrayList<>();
//        if (artists == null) {
//            return names;
//        }
//        for (int i = 0; i < artists.size(); i++) {
//            JSONObject artist = artists.getJSONObject(i);
//            if (artist == null) {
//                continue;
//            }
//            String name = firstNonBlank(artist.getString("name"),
//                    artist.getString("simple_display_name"),
//                    artist.getString("simpleDisplayName"));
//            if (StringUtils.isBlank(name)) {
//                JSONObject userInfo = firstUserInfo(artist);
//                if (userInfo != null) {
//                    name = firstNonBlank(userInfo.getString("nickname"), userInfo.getString("name"));
//                }
//            }
//            if (StringUtils.isNotBlank(name)) {
//                names.add(name);
//            }
//        }
//        return names;
//    }
//
//    /**
//     * 解析歌手 id 列表
//     */
//    public static List<String> artistIds(JSONArray artists) {
//        List<String> ids = new ArrayList<>();
//        if (artists == null) {
//            return ids;
//        }
//        for (int i = 0; i < artists.size(); i++) {
//            JSONObject artist = artists.getJSONObject(i);
//            if (artist == null) {
//                continue;
//            }
//            String id = firstNonBlank(artist.getString("id"), artist.getString("artist_id"));
//            if (StringUtils.isBlank(id)) {
//                JSONObject userInfo = firstUserInfo(artist);
//                if (userInfo != null) {
//                    id = firstNonBlank(userInfo.getString("id"), userInfo.getString("uid"));
//                }
//            }
//            if (StringUtils.isNotBlank(id)) {
//                ids.add(id);
//            }
//        }
//        return ids;
//    }
//
//    /**
//     * 取 artist 节点中的 user_info
//     */
//    public static JSONObject firstUserInfo(JSONObject artist) {
//        if (artist == null) {
//            return null;
//        }
//        JSONObject userInfo = artist.getJSONObject("user_info");
//        if (userInfo == null) {
//            userInfo = artist.getJSONObject("userInfo");
//        }
//        return userInfo;
//    }
//
//    /**
//     * 从 artist 节点解析头像（对齐 qishui-api normalizers.normalizeArtist）
//     * <p>
//     * artist.url_avatar 优先，其次 user_info.medium_avatar_url / thumb_avatar_url
//     * </p>
//     */
//    public static String parseArtistAvatar(JSONObject artist) {
//        if (artist == null) {
//            return "";
//        }
//        JSONObject userInfo = firstUserInfo(artist);
//        String avatar = pickUrl(artist.getJSONObject("url_avatar"));
//        if (StringUtils.isBlank(avatar) && userInfo != null) {
//            avatar = firstNonBlank(
//                    pickUrl(userInfo.getJSONObject("medium_avatar_url")),
//                    pickUrl(userInfo.getJSONObject("thumb_avatar_url")),
//                    userInfo.getString("medium_avatar_url"),
//                    userInfo.getString("thumb_avatar_url"),
//                    userInfo.getString("avatar_url"));
//        }
//        if (StringUtils.isBlank(avatar)) {
//            avatar = firstNonBlank(artist.getString("avatar_url"), artist.getString("avatarUrl"));
//        }
//        return avatar;
//    }
//
//    /**
//     * 统一 JSON 解析（失败与异常都收敛为 null）
//     */
//    private static JSONObject parse(String body, String action) {
//        if (isFailed(body)) {
//            log.warn("汽水音乐请求失败[{}]: {}", action, StringUtils.isBlank(body) ? "空响应" : body);
//            return null;
//        }
//        try {
//            JSONObject json = JSONObject.parseObject(body);
//            if (json == null) {
//                log.warn("汽水音乐响应解析为空[{}]", action);
//            }
//            return json;
//        } catch (Exception e) {
//            log.warn("汽水音乐响应解析异常[{}]: {}", action, e.getMessage());
//            return null;
//        }
//    }
//
//    /**
//     * 原始响应
//     */
//    @Data
//    public static class HttpResponse {
//        /**
//         * HTTP 状态码，-1 表示请求异常
//         */
//        private int code = -1;
//        /**
//         * 响应体
//         */
//        private String body;
//        /**
//         * Set-Cookie 列表
//         */
//        private List<String> setCookies = new ArrayList<>();
//
//        /**
//         * 响应体转 JSON
//         */
//        public JSONObject json() {
//            if (isFailed(body)) {
//                return null;
//            }
//            try {
//                return JSONObject.parseObject(body);
//            } catch (Exception e) {
//                return null;
//            }
//        }
//    }
//}
