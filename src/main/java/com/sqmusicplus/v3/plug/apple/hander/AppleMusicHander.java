package com.sqmusicplus.v3.plug.apple.hander;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.base.entity.DownloadInfo;
import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.config.exception.SQException;
import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperCodeResult;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperLoginResult;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperStatus;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperToken;
import com.sqmusicplus.v3.plug.apple.enums.AppleKeepMode;
import com.sqmusicplus.v3.plug.apple.enums.AppleTranscodeMode;
import com.sqmusicplus.v3.plug.apple.utils.AppleAudioFetcher;
import com.sqmusicplus.v3.plug.apple.utils.AppleDownloadTrace;
import com.sqmusicplus.v3.plug.apple.utils.AppleDownloadValidator;
import com.sqmusicplus.v3.plug.apple.utils.AppleQualityUtils;
import com.sqmusicplus.v3.plug.apple.utils.AppleStreamUtils;
import com.sqmusicplus.v3.plug.apple.utils.AppleTranscodeUtils;
import com.sqmusicplus.v3.plug.apple.utils.AppleTokenStore;
import com.sqmusicplus.v3.plug.apple.utils.AppleWrapperApiUtils;
import com.sqmusicplus.v3.plug.apple.utils.WrapperLiteApiUtils;
import com.sqmusicplus.v3.plug.base.hander.SearchHander;
import com.sqmusicplus.v3.plug.base.hander.SearchHanderAbstract;
import com.sqmusicplus.v3.plug.entity.*;
import com.sqmusicplus.v3.utils.DownloadUtils;
import com.sqmusicplus.v3.utils.LrcUtils;
import com.sqmusicplus.v3.utils.OkHttpUtils;
import com.sqmusicplus.v3.utils.SafeFileUtil;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;



/**
 * @Classname AppleMusicHander
 * @Description TODO
 * @Version 1.0.0
 * @Date 2025/10/11 11:16
 * @Created by SQ
 */
@Component("appleMusicHander")
@Slf4j
public class AppleMusicHander extends SearchHanderAbstract {

    /**
     * apple 搜索接口地址的默认值，配置项 plug.apple.baseurl 未填时使用
     */
    private static final String DEFAULT_BASE_WEB_URL = "https://api.music.apple.com";

    /**
     * 官方 API 域名
     */
    private static final String API_HOST = "api.music.apple.com";

    /**
     * 网页播放器（amp-api）域名
     * <p>歌词是受保护资源：同一个开发者 token + 同一个 media-user-token，走 api.music.apple.com
     * 固定返回 400 {@code Insufficient Permissions / 40012}，换成 amp-api 就能正常拿到 TTML。
     * 所以歌词请求必须走这个域名，不能跟着 baseurl 配置走。</p>
     */
    private static final String AMP_API_HOST = "amp-api.music.apple.com";

    /**
     * 商店地区默认值，配置项 plug.apple.storefront 未填时使用
     */
    private static final String DEFAULT_STOREFRONT = "cn";

    /**
     * 请求头 Origin 默认值，配置项 plug.apple.origin 未填时使用
     * <p>网页侧接口（amp-api）不带 Origin 会被判成非法来源，带上对 api.music.apple.com 无副作用</p>
     */
    private static final String DEFAULT_ORIGIN = "https://music.apple.com";

    /**
     * 判断「已存在的文件能不能用」的体积下限
     * <p>128k 的 1 分钟也有 1MB，低于 200KB 基本是错误页或截断，不能算已下载。</p>
     */
    private static final long MIN_USABLE_AUDIO_BYTES = 200_000L;

    /**
     * 请求头 Accept-Language / 歌词语言参数默认值
     */
    private static final String DEFAULT_LANGUAGE = "zh-Hans";

    /**
     * 目录接口 limit 上限，超过会被 Apple 判成非法参数（400 limit may not be supplied）
     */
    private static final int MAX_LIMIT = 25;

    /**
     * limit 缺省值（接口默认就是 10）
     */
    private static final int DEFAULT_LIMIT = 10;

    /**
     * 关系节点最多翻多少页，防止 next 死循环
     */
    private static final int MAX_PAGE = 50;

    /**
     * 失败响应日志里最多打多少字符
     */
    private static final int LOG_BODY_LIMIT = 500;

    /**
     * apple 插件配置全部走数据库配置项（SetConfigEnum 里的 PLUG_APPLE_*），不再需要 yml 配置类
     */
    @Override
    public <C> C getConfig() {
        return null;
    }

    /**
     * 读取搜索接口地址：配置项 plug.apple.baseurl 优先，缺失时用官方地址
     *
     * @return 不带结尾斜杠的地址
     */
    private String getBaseWebUrl() {
        String url = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_BASEURL);
        if (StringUtils.isBlank(url)) {
            url = DEFAULT_BASE_WEB_URL;
        }
        url = url.trim();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /**
     * 读取歌词接口地址：把 baseurl 里的 api.music.apple.com 换成 amp-api.music.apple.com
     * <p>实测同一个账号、同一组 token：</p>
     * <ul>
     *     <li>{@code api.music.apple.com/.../syllable-lyrics} → 400
     *         {@code Insufficient Permissions - 'syllable-lyrics' entities require permissions}；</li>
     *     <li>{@code amp-api.music.apple.com/.../syllable-lyrics} → 200，正常返回 TTML。</li>
     * </ul>
     * <p>自建反代（baseurl 不是官方域名）时原样使用，不做替换。</p>
     *
     * @return 歌词接口地址，不带结尾斜杠
     */
    private String getLyricBaseUrl() {
        String base = getBaseWebUrl();
        if (base.contains(API_HOST) && !base.contains(AMP_API_HOST)) {
            return base.replace(API_HOST, AMP_API_HOST);
        }
        return base;
    }

    /**
     * 读取商店地区：配置项 plug.apple.storefront 优先，缺失时用 cn
     *
     * @return ISO 3166 两位地区码
     */
    private String getStorefront() {
        String storefront = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_STOREFRONT);
        return StringUtils.isBlank(storefront) ? DEFAULT_STOREFRONT : storefront.trim();
    }

    /**
     * 读取 authorization token，缺失直接报错（继续请求只会拿到 401）
     *
     * @return token
     */
    private String getToken() {
        String token = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_TOKEN);
        if (StringUtils.isBlank(token)) {
            throw new SQException("apple token 未配置，请先在插件配置里填入 token");
        }
        return token.trim();
    }

    /**
     * 读取请求头 Origin：配置项 plug.apple.origin 优先，缺失时用 https://music.apple.com
     */
    private String getOrigin() {
        String origin = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_ORIGIN);
        return StringUtils.isBlank(origin) ? DEFAULT_ORIGIN : origin.trim();
    }

    /**
     * 读取媒体用户 token（登录后由 cookie 解析出来），为空时不带这个请求头
     */
    private String getMediaUserToken() {
        return SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_MEDIAUSERTOKEN);
    }

    @Override
    public String getPlugName() {
        return "apple";
    }


    public void init(){

    }

    // ================================ apple 音乐（登录 / 验证码 / token，均走 wrapper 数据卷） ================================

    /**
     * 查询登录态：是否已登录、是否在等 2FA 验证码
     *
     * @return 登录态；数据卷读不到时 ok=false 并带 error
     */
    public AppleWrapperStatus getLoginStatus() {
        AppleWrapperStatus status = AppleWrapperApiUtils.loginState();
        if (status.isOk()) {
            log.info("apple 登录态：loggedIn={}，needsCode={}，dataDir={}",
                    status.isLoggedIn(), status.isNeedsCode(), status.getDataDir());
        } else {
            log.warn("apple 登录态查询失败：{}", status.getError());
        }
        return status;
    }

    /**
     * 查询 wrapper 服务状态：登录态、容器内登录脚本状态、wrapper-lite 接口是否可达
     *
     * @return 服务状态（wrapper-lite 接口不可达时 serviceOk=false）
     */
    public AppleWrapperStatus getWrapperStatus() {
        return AppleWrapperApiUtils.status();
    }

    /**
     * 登录：保存账号密码 + 把登录请求写进共享数据卷
     * <p>wrapper-lite 没有登录接口，登录进程只能起在它自己的容器里；本服务与它共用数据卷，
     * 所以 {@link AppleWrapperApiUtils#login} 会把 {@code login.request} 和 {@code wrapper-login.sh}
     * 写进卷里，返回需要执行的容器内命令。验证码与 token 同步仍由后端自动完成。</p>
     * <p>已有登录态时不会重复登录（重启、页面刷新都会调到这里），需要换号或重登请传 {@code force=true}。</p>
     * <p>账号密码只在首次登录时需要：传了就会写进配置表（{@code plug.apple.username} /
     * {@code plug.apple.password}），之后空参调用直接取库里的值。</p>
     *
     * @param username Apple 账号，可空；为空沿用配置里的值
     * @param password Apple 密码，可空；为空沿用配置里的值
     * @param force    true 无条件重新登录；false 已有登录态直接返回
     * @return 登录状态与下一步动作
     */
    public AppleWrapperLoginResult login(String username, String password, boolean force) {
        AppleWrapperLoginResult result = AppleWrapperApiUtils.login(username, password, force);
        if (!result.isOk()) {
            log.warn("apple 登录流程执行失败：{}", result.getError());
            return result;
        }
        log.info("apple 登录结果：loggedIn={}，needCode={}，needRestart={}，command={}",
                result.getLoggedIn(), result.getNeedCode(), result.getNeedRestart(), result.getCommand());
        return result;
    }

    /**
     * 登录（默认强制重登：即使已有登录态也重新登录）
     *
     * @param username Apple 账号，可空
     * @param password Apple 密码，可空
     * @return 登录状态与下一步动作
     */
    public AppleWrapperLoginResult login(String username, String password) {
        return login(username, password, true);
    }

    /**
     * 提交手机收到的 2FA 验证码
     *
     * @param code 4~8 位数字验证码
     * @return 提交结果；loginSuccessful=null 表示验证码已写入但还没等到登录结果
     */
    public AppleWrapperCodeResult verifyCode(String code) {
        AppleWrapperCodeResult result = AppleWrapperApiUtils.verifyCode(code);
        if (result.isOk()) {
            log.info("apple 验证码已提交：loginSuccessful={}，message={}",
                    result.getLoginSuccessful(), result.getMessage());
            //登录成功后直接把临时 token / 长期 token 写回插件配置，省掉手动刷新一步
            if (Boolean.TRUE.equals(result.getLoginSuccessful())) {
                boolean refreshed = refreshToken();
                log.info("apple 登录成功，自动刷新 token{}", refreshed ? "并写入配置" : "失败（可在配置页重新获取）");
            }
        } else {
            log.warn("apple 验证码提交失败：{}", result.getError());
        }
        return result;
    }

    /**
     * 读取 token：临时 token（dev，约 1 小时过期）与长期 token（music）
     *
     * @return token 结果，来源是 wrapper 容器里的 kvs.sqlitedb
     */
    public AppleWrapperToken getWrapperToken() {
        return AppleWrapperApiUtils.getToken();
    }

    /**
     * 读取 token 并写回插件配置（plug.apple.token / plug.apple.mediausertoken）
     *
     * @return 是否写入成功
     */
    public boolean refreshToken() {
        AppleWrapperToken token = AppleWrapperApiUtils.getToken();
        if (token == null || !token.isOk()) {
            log.warn("apple token 刷新失败：{}", token == null ? "读取结果为空" : token.getError());
            return false;
        }
        boolean saved = AppleWrapperApiUtils.saveToken(token);
        log.info("apple token 刷新完成，临时token{}，长期token{}，写入配置{}",
                token.pickTempToken() == null ? "缺失" : "已获取",
                token.pickLongTermToken() == null ? "缺失" : "已获取",
                saved ? "成功" : "失败");
        return saved;
    }

    // ================================ apple 对外接口（搜索 / 详情 / 歌词） ================================

    /**
     * 构建请求
     * <p>查询参数统一交给 {@link HttpUrl} 编码：手拼 {@code &} 时多字节字符、空格、加号都会出问题，
     * 之前把空格替换成 {@code +} 再 URLEncode 会变成 {@code %2B}（搜"周 杰伦"直接搜不到）。</p>
     *
     * <p>authorization / Media-User-Token 都在方法内部取配置（{@link #getToken()} /
     * {@link #getMediaUserToken()}），调用方不用再传 token，避免漏带媒体用户 token。</p>
     *
     * @param url    完整地址
     * @param params 查询参数，可空
     * @return 请求对象
     */
    public Request buildRequest(String url, HashMap<String, String> params) {
        HttpUrl httpUrl = HttpUrl.parse(url);
        if (httpUrl == null) {
            throw new SQException("apple 接口地址非法：" + url);
        }
        HttpUrl.Builder urlBuilder = httpUrl.newBuilder();
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (StringUtils.isNotBlank(entry.getKey()) && entry.getValue() != null) {
                    urlBuilder.addQueryParameter(entry.getKey(), entry.getValue());
                }
            }
        }
        Request.Builder requestBuilder = new Request.Builder()
                .url(urlBuilder.build())
                .addHeader("authorization", "Bearer " + getToken())
                .addHeader("origin", getOrigin())
                .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0")
                .addHeader("Accept", "application/json")
                .addHeader("Accept-Language", DEFAULT_LANGUAGE)
                // 移除Accept-Encoding，让OkHttp自动处理解压
                .addHeader("content-type", "application/json")
                .addHeader("x-apple-renewal", "true")
                .addHeader("DNT", "1")
                .addHeader("Connection", "keep-alive")
                .addHeader("Sec-Fetch-Dest", "empty")
                .addHeader("Sec-Fetch-Mode", "cors")
                .addHeader("Sec-Fetch-Site", "same-site");
        //登录态相关的数据（资料库等）才需要 Media-User-Token，公共目录不需要，配了才带
        String mediaUserToken = getMediaUserToken();
        if (StringUtils.isNotBlank(mediaUserToken)) {
            requestBuilder.addHeader("Media-User-Token", mediaUserToken.trim());
        }
        return requestBuilder.build();
    }
    Request buildRequest(String url) {
        return buildRequest(url, null);
    }
    /**
     * 结果处理
     * @param response
     * @return
     */
    public String handleResult(Response response) {

        //如果是 401 错误，重新获取token
        if (response.code() == 401) {
            throw new SQException("token失效请使用cookie重新刷新token");
            //重新获取token 如果获取失败则返回错误信息

        }
        //如果是200
        if (response.code() == 200) {
            try {
                return response.body().string();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        //否则返回错误信息
        return null;
    }

    /**
     * 发一次 GET 并解析成 JSON
     *
     * @param url    完整地址（也可以直接传 next 的相对路径）
     * @param params 查询参数，可空
     * @param scene  日志里标识调用方（哪个接口）
     * @return 响应 JSON；失败返回 null（401 直接抛异常提示换 token）
     */
    private JSONObject requestJson(String url, HashMap<String, String> params, String scene) {
        return requestJson(buildRequest(absoluteUrl(url), params), scene);
    }

    /**
     * 执行请求并解析 JSON：非 200 只记日志返回 null，不再把错误吞成"空结果"
     *
     * @param request 请求对象
     * @param scene   日志里标识调用方
     * @return 响应 JSON；失败返回 null
     */
    private JSONObject requestJson(Request request, String scene) {
        try (Response response = OkHttpUtils.newCall(request).execute()) {
            int code = response.code();
            String body = response.body() == null ? null : response.body().string();
            if (code == 401) {
                log.warn("apple {} 返回 401，token 已失效，url={}", scene, request.url());
                throw new SQException("token失效请使用cookie重新刷新token");
            }
            if (code != 200) {
                log.warn("apple {} 请求失败，httpCode={}，url={}，响应={}", scene, code, request.url(),
                        StringUtils.isBlank(body) ? "空" : abbreviate(body));
                return null;
            }
            log.info("apple {} httpCode={}，url={}", scene, code, request.url());
            if (StringUtils.isBlank(body)) {
                log.warn("apple {} 响应体为空，url={}", scene, request.url());
                return null;
            }
            return JSONObject.parseObject(body);
        } catch (IOException e) {
            log.error("apple {} 请求异常，url={}", scene, request.url(), e);
            throw new SQException("apple 接口请求异常：" + e.getMessage());
        }
    }

    /**
     * 相对路径补全成完整地址（next 链接都是 /v1/... 这种站内绝对路径）
     *
     * @param path 相对路径或完整地址
     * @return 完整地址
     */
    private String absoluteUrl(String path) {
        if (StringUtils.isBlank(path)) {
            return null;
        }
        String trimmed = path.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        String base = getBaseWebUrl();
        return trimmed.startsWith("/") ? base + trimmed : base + "/" + trimmed;
    }

    /**
     * 日志用的响应体截断
     */
    private String abbreviate(String body) {
        return body.length() <= LOG_BODY_LIMIT ? body : body.substring(0, LOG_BODY_LIMIT) + "...";
    }

    /**
     * 歌词请求：失败时要能按 Apple 的错误码给出不同提示，所以单独走一条
     * <p>{@link #requestJson(Request, String)} 失败一律返回 null，调用方没法区分
     * 「token 没有歌词权益（40012）」「token 不是登录态（40403）」「开发者 token 过期（401）」，
     * 日志里只能写一句含糊的"取不到"。</p>
     *
     * @param url      歌词接口地址
     * @param params   查询参数
     * @param songId   歌曲 id（日志用）
     * @return 响应 JSON；失败返回 null（失败原因已写进日志）
     */
    private JSONObject requestLyricJson(String url, HashMap<String, String> params, String songId) {
        Request request = buildRequest(url, params);
        try (Response response = OkHttpUtils.newCall(request).execute()) {
            int code = response.code();
            String body = response.body() == null ? null : response.body().string();
            if (code == 200 && StringUtils.isNotBlank(body)) {
                log.info("apple 歌词[{}] httpCode={}，url={}", songId, code, request.url());
                return JSONObject.parseObject(body);
            }
            log.warn("apple 歌词[{}] 请求失败，httpCode={}，错误={}，排查方向：{}，url={}", songId, code,
                    appleError(body), lyricErrorHint(code, body), request.url());
            return null;
        } catch (IOException e) {
            log.error("apple 歌词[{}] 请求异常，url={}", songId, request.url(), e);
            return null;
        }
    }

    /**
     * 从 Apple 的错误响应里取出可读的错误信息：{@code errors[0].title / code / detail}
     *
     * @param body 响应体
     * @return 形如 {@code Insufficient Permissions/40012：'syllable-lyrics' entities require permissions}
     */
    private String appleError(String body) {
        if (StringUtils.isBlank(body)) {
            return "响应体为空";
        }
        try {
            JSONArray errors = JSONObject.parseObject(body).getJSONArray("errors");
            if (errors != null && !errors.isEmpty()) {
                JSONObject error = errors.getJSONObject(0);
                return error.getString("title") + "/" + error.getString("code") + "：" + error.getString("detail");
            }
        } catch (Exception ignored) {
            // 不是 JSON 就按原文截断，交给下面的日志
        }
        return abbreviate(body);
    }

    /**
     * 歌词失败的错误码到排查方向
     * <ul>
     *     <li>401：开发者 token（plug.apple.token）过期；</li>
     *     <li>40012 / Insufficient Permissions：media-user-token 没有歌词权益，账号不是 Apple Music 订阅号，
     *         或者 token 与登录账号不一致；域名已固定走 amp-api，不用再怀疑域名；</li>
     *     <li>40403 / No related resources：media-user-token 无效（没登录、已失效，或填成了开发者 token）。</li>
     * </ul>
     */
    private String lyricErrorHint(int httpCode, String body) {
        if (httpCode == 401) {
            return "开发者 token 已失效，重新获取 plug.apple.token";
        }
        String error = appleError(body);
        if (error.contains("40012") || error.contains("Insufficient Permissions")) {
            return "media-user-token 没有歌词权益：确认 plug.apple.mediausertoken 取自订阅账号，"
                    + "且与 plug.apple.token 属于同一个登录会话（歌词只对订阅账号开放）";
        }
        if (error.contains("40403") || error.contains("No related resources")) {
            return "media-user-token 无效：重新登录后从 wrapper 的 kvs 里取长期 token（MUSIC_TOKEN）填到 "
                    + "plug.apple.mediausertoken，不要填开发者 token";
        }
        return "按 httpCode 与错误信息排查 token 与订阅状态";
    }

    // ---------------------------------------------------------------- 搜索

    /**
     * 搜索建议（联想词）
     * <p>接口：{@code GET /v1/catalog/{storefront}/search/suggestions?term=&kinds=terms}，
     * 少了 {@code kinds} 会直接 400（Missing Parameter - One or more kinds must be specified）；
     * 返回结构是 {@code results.suggestions[].displayTerm/searchTerm}，不是老文档里的 {@code results.terms[]}。</p>
     *
     * @param searchKey 关键字
     * @return 联想词列表，失败返回空列表
     */
    @Override
    public List<String> searchTip(String searchKey) {
        List<String> tips = new ArrayList<>();
        if (StringUtils.isBlank(searchKey)) {
            return tips;
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("term", searchKey);
        params.put("kinds", "terms");
        params.put("limit", "10");
        String url = getBaseWebUrl() + "/v1/catalog/" + getStorefront() + "/search/suggestions";
        JSONObject json = requestJson(url, params, "searchTip");
        if (json == null) {
            return tips;
        }
        JSONObject results = json.getJSONObject("results");
        if (results == null) {
            log.warn("apple searchTip 响应里没有 results 节点，实际结构：{}", json.keySet());
            return tips;
        }
        //现在的结构：results.suggestions[].kind/searchTerm/displayTerm
        JSONArray suggestions = results.getJSONArray("suggestions");
        if (suggestions != null) {
            for (int i = 0; i < suggestions.size(); i++) {
                JSONObject item = suggestions.getJSONObject(i);
                String term = item.getString("displayTerm");
                if (StringUtils.isBlank(term)) {
                    term = item.getString("searchTerm");
                }
                addTip(tips, term);
            }
        }
        //老结构兜底：results.terms[]
        JSONArray terms = results.getJSONArray("terms");
        if (terms != null) {
            for (int i = 0; i < terms.size(); i++) {
                addTip(tips, terms.getString(i));
            }
        }
        return tips;
    }

    private void addTip(List<String> tips, String term) {
        if (StringUtils.isNotBlank(term) && !tips.contains(term)) {
            tips.add(term.trim());
        }
    }

    /**
     * 关键字搜单曲
     * <p>搜索接口只返回精简的歌曲节点（没有专辑 id、音质、歌词），所以按 id 再批量查一次详情。</p>
     *
     * @param searchKeyData 关键字与分页
     * @return 搜索结果
     */
    @Override
    public PlugSearchResult<PlugSearchMusicResult> querySongByName(SearchKeyData searchKeyData) {
        String searchKey = searchKeyData.getSearchkey();
        List<PlugSearchMusicResult> records = new ArrayList<>();
        int total = 0;
        if (StringUtils.isBlank(searchKey)) {
            return buildSearchResult(searchKeyData, total, records);
        }
        int limit = limit(searchKeyData);
        int offset = offset(searchKeyData, limit);
        HashMap<String, String> params = new HashMap<>();
        params.put("term", searchKey);
        params.put("types", "songs");
        params.put("limit", String.valueOf(limit));
        params.put("offset", String.valueOf(offset));

        JSONObject songsNode = searchNode("querySongByName", params, "songs");
        if (songsNode != null) {
            JSONArray data = songsNode.getJSONArray("data");
            total = calcTotal(songsNode, data, offset, limit);
            if (data != null) {
                ArrayList<String> songids = new ArrayList<>();
                for (int i = 0; i < data.size(); i++) {
                    songids.add(data.getJSONObject(i).getString("id"));
                }
                for (Music music : querySongByIds(songids)) {
                    records.add(toSearchMusicResult(music));
                }
            }
        }
        return buildSearchResult(searchKeyData, total, records);
    }

    /**
     * 关键字搜歌手
     * <p>歌手的名字、头像都在 {@code attributes} 下（{@code attributes.name / attributes.artwork.url}），
     * 顶层没有 name；头像节点个别歌手没有，取值要判空。</p>
     * <p>加 {@code include=albums} 后命中项会带 {@code relationships.albums}，把这一页的专辑放进
     * {@link }；接口一页最多 25 张，需要全量专辑请走
     * {@link #queryArtistById(String)} 或 {@link #getAlbumsByArtist(String)}（这两个会翻 next）。</p>
     *
     * @param searchKeyData 关键字与分页
     * @return 搜索结果
     */
    @Override
    public PlugSearchResult<PlugSearchArtistResult> queryArtistByName(SearchKeyData searchKeyData) {
        String searchKey = searchKeyData.getSearchkey();
        ArrayList<PlugSearchArtistResult> records = new ArrayList<>();
        int total = 0;
        if (StringUtils.isBlank(searchKey)) {
            return buildSearchResult(searchKeyData, total, records);
        }
        int limit = limit(searchKeyData);
        int offset = offset(searchKeyData, limit);
        HashMap<String, String> params = new HashMap<>();
        params.put("term", searchKey);
        params.put("types", "artists");
        params.put("limit", String.valueOf(limit));
        params.put("offset", String.valueOf(offset));
        //带上专辑关系，命中项里才有 relationships.albums
        params.put("include", "albums");

        JSONObject artistsNode = searchNode("queryArtistByName", params, "artists");
        if (artistsNode != null) {
            JSONArray data = artistsNode.getJSONArray("data");
            total = calcTotal(artistsNode, data, offset, limit);
            if (data != null) {
                for (int i = 0; i < data.size(); i++) {
                    JSONObject artist = data.getJSONObject(i);
                    JSONObject attributes = artist.getJSONObject("attributes");
                    String artistId = artist.getString("id");
                    String artistName = artistName(artist);
                    PlugSearchArtistResult result = new PlugSearchArtistResult();
                    result.setArtistid(artistId);
                    result.setArtistName(artistName);
                    result.setPic(artworkUrl(attributes));
                    //搜索命中项只带第一页专辑，不再逐页翻（25 个歌手翻全部专辑请求量太大）
                    result.setPlugName(getPlugName());
                    result.setDataInfo(artist);
                    records.add(result);
                }
            }
        }
        return buildSearchResult(searchKeyData, total, records);
    }

    /**
     * 关键字搜专辑
     * <p>专辑结果把名字放在 {@code attributes.name}，歌手名在 {@code attributes.artistName}，
     * 但没有歌手 id。搜索接口的命中项不带 relationships（实测加 {@code include=artists} 也不返回），
     * 所以拿这一页的专辑 id 再请求一次批量专辑接口 {@code /albums?ids=...&include=artists} 补歌手 id，
     * 顺便把 artists 关系塞回 {@code dataInfo.relationships}，前端拿到的结构和专辑详情一致。</p>
     *
     * @param searchKeyData 关键字与分页
     * @return 搜索结果
     */
    @Override
    public PlugSearchResult<PlugSearchAlbumResult> queryAlbumByName(SearchKeyData searchKeyData) {
        String searchKey = searchKeyData.getSearchkey();
        ArrayList<PlugSearchAlbumResult> records = new ArrayList<>();
        int total = 0;
        if (StringUtils.isBlank(searchKey)) {
            return buildSearchResult(searchKeyData, total, records);
        }
        int limit = limit(searchKeyData);
        int offset = offset(searchKeyData, limit);
        HashMap<String, String> params = new HashMap<>();
        params.put("term", searchKey);
        params.put("types", "albums");
        params.put("limit", String.valueOf(limit));
        params.put("offset", String.valueOf(offset));

        JSONObject albumsNode = searchNode("queryAlbumByName", params, "albums");
        if (albumsNode != null) {
            JSONArray data = albumsNode.getJSONArray("data");
            total = calcTotal(albumsNode, data, offset, limit);
            if (data != null) {
                //搜索命中项不带歌手关系，先收齐 id 批量补一次
                ArrayList<String> albumIds = new ArrayList<>();
                for (int i = 0; i < data.size(); i++) {
                    albumIds.add(data.getJSONObject(i).getString("id"));
                }
                Map<String, JSONObject> artistMap = queryAlbumArtists(albumIds);
                for (int i = 0; i < data.size(); i++) {
                    JSONObject album = data.getJSONObject(i);
                    JSONObject attributes = album.getJSONObject("attributes");
                    String albumId = album.getString("id");
                    String artistName = attributes == null ? null : attributes.getString("artistName");
                    String artistId = null;
                    JSONObject artistNode = artistMap.get(albumId);
                    if (artistNode != null) {
                        artistId = artistNode.getString("id");
                        String name = artistName(artistNode);
                        if (StringUtils.isNotBlank(name)) {
                            artistName = name;
                        }
                        fillArtistRelationship(album, artistNode);
                    }
                    PlugSearchAlbumResult result = new PlugSearchAlbumResult();
                    result.setAlbumid(albumId);
                    result.setAlbumName(attributes == null ? null : attributes.getString("name"));
                    result.setArtistName(artistName);
                    result.setArtistid(artistId);
                    result.setPic(artworkUrl(attributes));
                    result.setPlugName(getPlugName());
                    result.setDataInfo(album);
                    records.add(result);
                }
            }
        }
        return buildSearchResult(searchKeyData, total, records);
    }

    /**
     * 批量补专辑的歌手信息
     * <p>{@code GET /v1/catalog/{storefront}/albums?ids=a,b,c&include=artists}，
     * 一次最多传这一页的专辑 id（不超过 25 个），返回专辑 id 到歌手节点的映射。</p>
     *
     * @param albumIds 专辑 id 列表
     * @return 专辑 id -> 歌手节点，失败返回空 map
     */
    private Map<String, JSONObject> queryAlbumArtists(List<String> albumIds) {
        HashMap<String, JSONObject> artistMap = new HashMap<>();
        if (albumIds == null || albumIds.isEmpty()) {
            return artistMap;
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("ids", String.join(",", albumIds));
        params.put("include", "artists");
        String url = getBaseWebUrl() + "/v1/catalog/" + getStorefront() + "/albums";
        JSONObject json = requestJson(url, params, "queryAlbumByName(artists)");
        if (json == null) {
            return artistMap;
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null) {
            return artistMap;
        }
        for (int i = 0; i < data.size(); i++) {
            JSONObject album = data.getJSONObject(i);
            JSONObject artistNode = firstRelationship(album, "artists");
            if (artistNode != null) {
                artistMap.put(album.getString("id"), artistNode);
            }
        }
        return artistMap;
    }

    /**
     * 把批量接口拿到的歌手节点补进专辑命中项的 relationships.artists，保持和专辑详情同构
     */
    private void fillArtistRelationship(JSONObject albumItem, JSONObject artistNode) {
        if (albumItem == null || artistNode == null) {
            return;
        }
        JSONObject relationships = albumItem.getJSONObject("relationships");
        if (relationships == null) {
            relationships = new JSONObject();
            albumItem.put("relationships", relationships);
        }
        JSONObject artists = new JSONObject();
        JSONArray artistData = new JSONArray();
        artistData.add(artistNode);
        artists.put("data", artistData);
        relationships.put("artists", artists);
    }

    /**
     * 搜索接口公共调用：{@code GET /v1/catalog/{storefront}/search}
     *
     * @param scene  日志标识
     * @param params 查询参数
     * @param type   songs / artists / albums
     * @return 对应类型的结果节点，失败返回 null
     */
    private JSONObject searchNode(String scene, HashMap<String, String> params, String type) {
        String url = getBaseWebUrl() + "/v1/catalog/" + getStorefront() + "/search";
        JSONObject json = requestJson(url, params, scene);
        if (json == null) {
            return null;
        }
        JSONObject results = json.getJSONObject("results");
        if (results == null) {
            log.warn("apple {} 响应里没有 results 节点，实际结构：{}", scene, json.keySet());
            return null;
        }
        JSONObject node = results.getJSONObject(type);
        if (node == null) {
            log.warn("apple {} 没有搜到 {}，results 下的节点：{}", scene, type, results.keySet());
        }
        return node;
    }

    private int limit(SearchKeyData searchKeyData) {
        Integer pageSize = searchKeyData.getPageSize();
        if (pageSize == null || pageSize <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(pageSize, MAX_LIMIT);
    }

    private int offset(SearchKeyData searchKeyData, int limit) {
        Integer pageIndex = searchKeyData.getPageIndex();
        int index = pageIndex == null || pageIndex <= 0 ? 1 : pageIndex;
        return (index - 1) * limit;
    }

    /**
     * 总数：有 next 说明后面还有，只能估一个下限，没有 next 就是准确的
     */
    private int calcTotal(JSONObject node, JSONArray data, int offset, int limit) {
        int size = data == null ? 0 : data.size();
        return StringUtils.isNotBlank(node.getString("next")) ? offset + size + limit : offset + size;
    }

    private <T> PlugSearchResult<T> buildSearchResult(SearchKeyData searchKeyData, int total, List<T> records) {
        PlugSearchResult<T> plugSearchResult = new PlugSearchResult<>();
        plugSearchResult.setSearchIndex(searchKeyData.getPageIndex())
                .setSearchSize(searchKeyData.getPageSize())
                .setPlugName(getPlugName())
                .setSearchTotal(total)
                .setSearchKeyWork(searchKeyData.getSearchkey())
                .setRecords(records);
        return plugSearchResult;
    }

    /**
     * Music 转成搜索结果
     */
    private PlugSearchMusicResult toSearchMusicResult(Music music) {
        PlugSearchMusicResult result = new PlugSearchMusicResult();
        result.setId(music.getId());
        result.setName(music.getMusicName());
        //插件约定：artistName 存歌手名，artistids 存歌手 id
        result.setArtistName(music.getMusicArtists());
        result.setArtistids(music.getArtistsIds());
        result.setPic(music.getMusicImage());
        result.setAlbumName(music.getMusicAlbum());
        result.setAlbumid(music.getAlbumId());
        result.setLyric(music.getMusicLyric());
        result.setLyricId(music.getMusicLyricTrans());
        result.setPlugName(getPlugName());
        result.setDuration(music.getMusicDuration() == null ? null : String.valueOf(music.getMusicDuration()));
        result.setBrTypes(music.getBits());
        return result;
    }

    // ---------------------------------------------------------------- 歌曲详情

    /**
     * 批量查歌曲详情
     * <p>接口：{@code GET /v1/catalog/{storefront}/songs?ids=&include=albums,artists&extend=extendedAssetUrls,audioVariants}。
     * {@code audioVariants} 返回这首歌支持哪些音质档位，音质不用再从 m3u8 猜。</p>
     * 不能再带 {@code include=lyrics}：token 没有 lyrics 权限时 Apple 直接 400
     * （Insufficient Permissions - 'lyrics' entities require permissions），整批都拿不到；
     * 歌词单独走 {@link #queryLyric(String)}。</p>
     * <p>另外封面在 {@code attributes.artwork.url}，不是 {@code relationships.artwork}，
     * 歌手/专辑节点要 include 才会出现在 relationships 里。</p>
     *
     * @param SongIds 歌曲 id 列表
     * @return 歌曲列表，失败返回空列表
     */
    public ArrayList<Music> querySongByIds(List<String> SongIds) {
        ArrayList<Music> musics = new ArrayList<>();
        if (SongIds == null || SongIds.isEmpty()) {
            return musics;
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("ids", String.join(",", SongIds));
        params.put("include", "albums,artists");
        //audioVariants 是 Apple 官方给的单曲音质清单（dolby-atmos/dolby-audio/hi-res-lossless/
        //lossless/lossy-stereo），比拿 m3u8 猜带宽准得多，音质直接按它来
        params.put("extend", "extendedAssetUrls,audioVariants");
        String url = getBaseWebUrl() + "/v1/catalog/" + getStorefront() + "/songs";
        JSONObject json = requestJson(url, params, "querySongByIds");
        if (json == null) {
            //个别地区 / 旧 token 不认 audioVariants 会整批 400，降级成只取 enhancedHls，
            //音质再走 m3u8 兜底，不能让搜索直接空掉
            log.warn("apple querySongByIds 带 audioVariants 失败，降级重试（音质回落 m3u8 解析）");
            params.put("extend", "extendedAssetUrls");
            json = requestJson(url, params, "querySongByIds(no audioVariants)");
        }
        if (json == null) {
            return musics;
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            log.warn("apple querySongByIds 没查到歌曲，ids={}", String.join(",", SongIds));
            return musics;
        }
        for (int i = 0; i < data.size(); i++) {
            Music music = songNodeToMusic(data.getJSONObject(i));
            if (music != null) {
                musics.add(music);
            }
        }
        //音质要逐首拉 enhancedHls 的 m3u8 才知道，统一并发补齐
        AppleQualityUtils.fillBits(musics);
        return musics;
    }

    /**
     * 歌曲节点转 Music：全字段从 attributes 取，relationship 只用来补专辑 id 和歌手 id
     *
     * @param song apple 的 songs 节点
     * @return Music，attributes 缺失时返回 null
     */
    private Music songNodeToMusic(JSONObject song) {
        if (song == null) {
            return null;
        }
        JSONObject attributes = song.getJSONObject("attributes");
        if (attributes == null) {
            log.warn("apple 歌曲[{}] 没有 attributes 节点，跳过", song.getString("id"));
            return null;
        }
        JSONObject albumNode = firstRelationship(song, "albums");
        String albumId = albumNode == null ? null : albumNode.getString("id");
        String albumName = attributes.getString("albumName");
        if (StringUtils.isBlank(albumName) && albumNode != null && albumNode.getJSONObject("attributes") != null) {
            albumName = albumNode.getJSONObject("attributes").getString("name");
        }

        ArrayList<String> artistIds = new ArrayList<>();
        ArrayList<String> artistNames = new ArrayList<>();
        JSONArray artistNodes = relationshipData(song, "artists");
        if (artistNodes != null) {
            for (int i = 0; i < artistNodes.size(); i++) {
                JSONObject artist = artistNodes.getJSONObject(i);
                artistIds.add(artist.getString("id"));
                String name = artistName(artist);
                if (StringUtils.isNotBlank(name)) {
                    artistNames.add(name);
                }
            }
        }
        if (artistNames.isEmpty() && StringUtils.isNotBlank(attributes.getString("artistName"))) {
            artistNames.add(attributes.getString("artistName"));
        }

        Long duration = attributes.getLong("durationInMillis");
        Music music = new Music()
                .setId(song.getString("id"))
                .setMusicImage(artworkUrl(attributes))
                .setMusicLyric("")
                .setMusicAlbum(albumName)
                //实体约定：musicArtists 存歌手名，artistsIds 存歌手 id
                .setMusicArtists(artistNames)
                .setArtistsIds(artistIds)
                .setMusicName(attributes.getString("name"))
                .setMusicDuration(duration)
                .setAlbumId(albumId)
                .setDataInfo(song)
                .setTags(toTags(attributes))
                .setCd(defaultInt(attributes.getInteger("discNumber"), 1))
                .setTrack(defaultInt(attributes.getInteger("trackNumber"), 1));

        //有 lyrics 权限时 include=lyrics 会带出 relationships.lyrics，这里顺手用上，没有就留空
        String lyric = lyricFromRelationship(song, albumName, artistNames, attributes.getString("name"));
        if (StringUtils.isNotBlank(lyric)) {
            music.setMusicLyric(lyric);
        }
        return music;
    }

    /**
     * 从 relationships.lyrics 里取 ttml 歌词（没有 lyrics 权限时这个节点不存在）
     */
    private String lyricFromRelationship(JSONObject song, String albumName, List<String> artistNames, String songName) {
        JSONObject lyricNode = firstRelationship(song, "lyrics");
        if (lyricNode == null || lyricNode.getJSONObject("attributes") == null) {
            return "";
        }
        JSONObject lyricAttributes = lyricNode.getJSONObject("attributes");
        String ttml = lyricAttributes.getString("ttml");
        if (StringUtils.isBlank(ttml)) {
            return "";
        }
        return LrcUtils.convertTtmlToLrc(ttml, StringUtils.defaultString(albumName),
                String.join("&", artistNames), StringUtils.defaultString(songName));
    }

    @Override
    public Music querySongById(String SongId) {
        if (StringUtils.isBlank(SongId)) {
            return null;
        }
        ArrayList<Music> musics = querySongByIds(List.of(SongId));
        return musics.isEmpty() ? null : musics.get(0);
    }

    @Override
    public Music querySongById(DownloadInfo downloadInfo) {
        return querySongById(downloadInfo.getDownloadMusicId());

    }

    // ---------------------------------------------------------------- 歌手

    /**
     * 歌手详情
     * <p>接口：{@code GET /v1/catalog/{storefront}/artists/{id}?include=albums&extend=extendedAssetUrls}。
     * 注意三个坑：一是不允许带 {@code limit}（400 limit may not be supplied）；
     * 二是 {@code editorialNotes} 个别歌手没有；三是头像也不一定都有。</p>
     * <p>返回值里的 {@link Artists#getAlbums()} 会带上全部专辑：接口默认只给 25 张，
     * 这里按 {@code relationships.albums.next} 继续翻页直到没有下一页。</p>
     *
     * @param artistId 歌手 id
     * @return 歌手信息，失败返回 null
     */
    @Override
    public Artists queryArtistById(String artistId) {
        if (StringUtils.isBlank(artistId)) {
            return null;
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("include", "albums");
        params.put("extend", "extendedAssetUrls");
        String url = getBaseWebUrl() + "/v1/catalog/" + getStorefront() + "/artists/" + artistId;
        JSONObject json = requestJson(url, params, "queryArtistById");
        if (json == null) {
            return null;
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            log.warn("apple queryArtistById 没查到歌手，artistId={}", artistId);
            return null;
        }
        JSONObject artistData = data.getJSONObject(0);
        JSONObject attributes = artistData.getJSONObject("attributes");
        if (attributes == null) {
            log.warn("apple 歌手[{}] 没有 attributes 节点", artistId);
            return null;
        }
        JSONObject editorialNotes = attributes.getJSONObject("editorialNotes");
        String artistName = attributes.getString("name");
        return new Artists()
                .setMusicArtistsName(artistName)
                .setMusicArtistsAlias(editorialNotes == null ? null : editorialNotes.getString("name"))
                .setMusicArtistsPhoto(artworkUrl(attributes))
                .setMusicArtistsDescribe(editorialNote(attributes, "standard"))
                .setId(artistId)
                .setAlbums(readArtistAlbums(artistData, artistId, artistName))
                .setDataInfo(artistData);
    }

    /**
     * 歌手名下的专辑列表（含 next 翻页）
     * <p>接口：{@code GET /v1/catalog/{storefront}/artists/{id}?include=albums}，
     * next 是站内绝对路径 {@code /v1/catalog/cn/artists/{id}/albums?offset=25}，
     * 直接拼在 base 后面请求，不能再重复带之前的 include 参数。</p>
     *
     * @param artistId 歌手 id
     * @return 专辑列表，失败返回空列表
     */
    @Override
    public List<Album> getAlbumsByArtist(String artistId) {
        if (StringUtils.isBlank(artistId)) {
            return new ArrayList<>();
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("include", "albums");
        params.put("extend", "extendedAssetUrls");
        String url = getBaseWebUrl() + "/v1/catalog/" + getStorefront() + "/artists/" + artistId;
        JSONObject json = requestJson(url, params, "getAlbumsByArtist");
        if (json == null) {
            return new ArrayList<>();
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            log.warn("apple getAlbumsByArtist 没查到歌手，artistId={}", artistId);
            return new ArrayList<>();
        }
        JSONObject artistData = data.getJSONObject(0);
        return readArtistAlbums(artistData, artistId, artistName(artistData));
    }

    /**
     * 从歌手节点里读全部专辑：首屏 {@code relationships.albums.data} + 按 next 继续翻页
     *
     * @param artistData 歌手节点
     * @param artistId   歌手 id（专辑节点里没有歌手关系，用它补齐）
     * @param artistName 歌手名（专辑节点没给 artistName 时兜底）
     * @return 专辑列表，没有关系节点返回空列表
     */
    private ArrayList<Album> readArtistAlbums(JSONObject artistData, String artistId, String artistName) {
        ArrayList<Album> albumList = new ArrayList<>();
        JSONObject albumsNode = relationship(artistData, "albums");
        if (albumsNode == null) {
            log.warn("apple 歌手[{}] 没有 albums 关系节点", artistId);
            return albumList;
        }
        albumList.addAll(toAlbumList(albumsNode.getJSONArray("data"), artistId, artistName));

        String next = albumsNode.getString("next");
        int page = 0;
        while (StringUtils.isNotBlank(next) && page++ < MAX_PAGE) {
            JSONObject nextJson = requestJson(buildRequest(absoluteUrl(next), null), "artist albums(page" + page + ")");
            if (nextJson == null) {
                break;
            }
            albumList.addAll(toAlbumList(nextJson.getJSONArray("data"), artistId, artistName));
            next = nextJson.getString("next");
        }
        return albumList;
    }

    /**
     * 专辑节点数组转 Album 列表
     * <p>坑：{@code attributes.artwork} 是对象不是数组（老代码按数组取会抛异常），
     * {@code editorialNotes} 可能只有 short 没有 standard。</p>
     */
    private ArrayList<Album> toAlbumList(JSONArray albumNodes, String artistId, String artistName) {
        ArrayList<Album> albums = new ArrayList<>();
        if (albumNodes == null) {
            return albums;
        }
        for (int i = 0; i < albumNodes.size(); i++) {
            JSONObject albumData = albumNodes.getJSONObject(i);
            JSONObject attributes = albumData.getJSONObject("attributes");
            if (attributes == null) {
                continue;
            }
            String albumArtist = attributes.getString("artistName");
            albums.add(new Album()
                    .setAlbumId(albumData.getString("id"))
                    .setAlbumName(attributes.getString("name"))
                    .setAlbumTime(attributes.getString("releaseDate"))
                    .setAlbumDescribe(editorialNote(attributes, "standard"))
                    .setAlbumArtist(StringUtils.isBlank(albumArtist) ? artistName : albumArtist)
                    .setAlbumArtistId(artistId)
                    .setAlbumImg(artworkUrl(attributes))
                    .setDataInfo(albumData));
        }
        return albums;
    }

    // ---------------------------------------------------------------- 专辑

    /**
     * 专辑详情（含全部曲目）
     * <p>接口：{@code GET /v1/catalog/{storefront}/albums/{id}?include=songs,artists&extend=extendedAssetUrls}，
     * 不允许带 {@code limit}；曲目在 {@code relationships.tracks} 里，且曲目节点只有 attributes
     * （没有 relationships.albums/artists/artwork），专辑 id 用当前专辑的 id 补齐。</p>
     *
     * @param albumId 专辑 id
     * @return 专辑信息，失败返回 null
     */
    @Override
    public Album queryAlbumById(String albumId) {
        if (StringUtils.isBlank(albumId)) {
            return null;
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("include", "songs,artists");
        //专辑里的曲目也带音质清单，省掉逐首拉 m3u8
        params.put("extend", "extendedAssetUrls,audioVariants");
        String url = getBaseWebUrl() + "/v1/catalog/" + getStorefront() + "/albums/" + albumId;
        JSONObject json = requestJson(url, params, "queryAlbumById");
        if (json == null) {
            return null;
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            log.warn("apple queryAlbumById 没查到专辑，albumId={}", albumId);
            return null;
        }
        JSONObject albumData = data.getJSONObject(0);
        JSONObject attributes = albumData.getJSONObject("attributes");
        if (attributes == null) {
            log.warn("apple 专辑[{}] 没有 attributes 节点", albumId);
            return null;
        }
        JSONObject artistNode = firstRelationship(albumData, "artists");
        String artistName = attributes.getString("artistName");
        String artistId = null;
        if (artistNode != null) {
            artistId = artistNode.getString("id");
            String name = artistName(artistNode);
            if (StringUtils.isNotBlank(name)) {
                artistName = name;
            }
        }

        ArrayList<Music> musics = new ArrayList<>();
        JSONObject tracksNode = relationship(albumData, "tracks");
        if (tracksNode != null) {
            musics.addAll(tracksToMusic(tracksNode.getJSONArray("data"), albumId));
            String next = tracksNode.getString("next");
            int page = 0;
            while (StringUtils.isNotBlank(next) && page++ < MAX_PAGE) {
                JSONObject nextJson = requestJson(buildRequest(absoluteUrl(next), null), "queryAlbumById(tracks page" + page + ")");
                if (nextJson == null) {
                    break;
                }
                musics.addAll(tracksToMusic(nextJson.getJSONArray("data"), albumId));
                next = nextJson.getString("next");
            }
        }

        return new Album()
                .setAlbumId(albumId)
                .setAlbumName(attributes.getString("name"))
                .setAlbumTime(attributes.getString("releaseDate"))
                .setAlbumDescribe(editorialNote(attributes, "standard"))
                .setAlbumArtist(artistName)
                .setAlbumArtistId(artistId)
                .setAlbumImg(artworkUrl(attributes))
                .setMusics(musics)
                .setDataInfo(albumData);
    }

    /**
     * 专辑曲目节点转 Music：曲目只带 attributes，歌手名是 attributes.artistName 一个字符串
     */
    private  ArrayList<Music> tracksToMusic(JSONArray tracks, String albumId) {
        ArrayList<Music> musics = new ArrayList<>();
        if (tracks == null) {
            return musics;
        }
        for (int i = 0; i < tracks.size(); i++) {
            JSONObject song = tracks.getJSONObject(i);
            JSONObject attributes = song.getJSONObject("attributes");
            if (attributes == null) {
                continue;
            }
            ArrayList<String> artistNames = new ArrayList<>();
            if (StringUtils.isNotBlank(attributes.getString("artistName"))) {
                artistNames.add(attributes.getString("artistName"));
            }
            Long duration = attributes.getLong("durationInMillis");
            Music music = new Music()
                    .setId(song.getString("id"))
                    .setMusicImage(artworkUrl(attributes))
                    .setMusicLyric("")
                    .setMusicAlbum(attributes.getString("albumName"))
                    .setMusicArtists(artistNames)
                    .setArtistsIds(new ArrayList<>())
                    .setMusicName(attributes.getString("name"))
                    .setMusicDuration(duration)
                    .setAlbumId(albumId)
                    .setDataInfo(song)
                    .setTags(toTags(attributes))
                    .setCd(defaultInt(attributes.getInteger("discNumber"), 1))
                    //专辑里没给曲目序号时用列表顺序兜底
                    .setTrack(defaultInt(attributes.getInteger("trackNumber"), i + 1));
            musics.add( music);
        }
        //音质要逐首拉 enhancedHls 的 m3u8 才知道，统一并发补齐
        AppleQualityUtils.fillBits(musics);
        return musics;
    }

    // ---------------------------------------------------------------- 歌词

    /**
     * 歌词
     * <p>接口：{@code GET /v1/catalog/{storefront}/songs/{id}/syllable-lyrics?l=zh-Hans&extend=ttmlLocalizations}，
     * 歌词在 {@code data[0].attributes.ttmlLocalizations}。</p>
     * <p>歌词是受保护资源，Apple 要求请求同时具备两样东西：</p>
     * <ol>
     *     <li>{@code Authorization: Bearer <开发者 token>}（能搜歌、能取详情的那个）；</li>
     *     <li>{@code Media-User-Token: <登录账号的 music user token>}，也就是插件配置
     *         {@code plug.apple.mediausertoken}（wrapper 登录后 kvs 里的长期 token）。</li>
     * </ol>
     * <p>而且域名必须走网页播放器用的 {@code amp-api.music.apple.com}（见 {@link #getLyricBaseUrl()}）：
     * 两个 token 都齐、账号也是订阅号，只要换成 {@code api.music.apple.com} 依然固定 400
     * {@code Insufficient Permissions}。这里只记日志返回空串，不抛异常打断整条下载链路。</p>
     *
     * @param SongId 歌曲 id
     * @return LRC 歌词，取不到返回空串
     */
    @Override
    public String queryLyric(String SongId) {
        if (StringUtils.isBlank(SongId)) {
            return "";
        }
        String mediaUserToken = getMediaUserToken();
        if (StringUtils.isBlank(mediaUserToken)) {
            log.warn("apple 歌词[{}] 缺少 plug.apple.mediausertoken：歌词是受保护资源，"
                    + "只带 Authorization 会固定返回 400 Insufficient Permissions，"
                    + "需要登录后的 music user token（MUSIC_TOKEN）一起来", SongId);
            //常见误配：把 MUSIC_TOKEN 当成开发者 token 填进了 plug.apple.token
            if (AppleTokenStore.isMusicUserToken(getToken())) {
                log.warn("apple plug.apple.token 的 payload 带 dsid/mid，看着是 MUSIC_TOKEN 而不是开发者 token；"
                        + "请用 /api/plug/apple/getToken 返回的 devToken 填 plug.apple.token，"
                        + "mediaUserToken 填 plug.apple.mediausertoken");
            }
        }
        Music music = querySongById(SongId);
        if (music == null) {
            log.warn("apple 歌词查询跳过：歌曲[{}] 详情没取到", SongId);
            return "";
        }
        if (StringUtils.isNotBlank(music.getMusicLyric())) {
            return music.getMusicLyric();
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("l", DEFAULT_LANGUAGE);
        params.put("extend", "ttmlLocalizations");
        String url = getLyricBaseUrl() + "/v1/catalog/" + getStorefront() + "/songs/" + SongId + "/syllable-lyrics";
        JSONObject json = requestLyricJson(url, params, SongId);
        if (json == null) {
            return "";
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            log.warn("apple 歌曲[{}] 没有歌词资源", SongId);
            return "";
        }
        JSONObject attributes = data.getJSONObject(0).getJSONObject("attributes");
        if (attributes == null) {
            return "";
        }
        String ttml = attributes.getString("ttmlLocalizations");
        if (StringUtils.isBlank(ttml)) {
            ttml = attributes.getString("ttml");
        }
        if (StringUtils.isBlank(ttml)) {
            log.warn("apple 歌曲[{}] 歌词节点里没有 ttmlLocalizations/ttml，实际字段：{}", SongId, attributes.keySet());
            return "";
        }
        return LrcUtils.convertTtmlToLrc(ttml,
                StringUtils.defaultString(music.getMusicAlbum()),
                String.join("&", music.getMusicArtists() == null ? new ArrayList<>() : music.getMusicArtists()),
                StringUtils.defaultString(music.getMusicName()));
    }

    /**
     * 下载链路补齐歌词：Apple 详情接口不能带 include=lyrics，歌词只能走 {@link #queryLyric(String)}。
     * 基类只有 music.getMusicLyric() 非空才落 .lrc 并写标签，所以必须在 afterAudioSaved 之前补上。
     * 取不到（没配 mediaUserToken / 无歌词权限 / 该曲无歌词）只记日志，不打断下载。
     */
    private void fillLyricForDownload(Music music) {
        if (music == null || StringUtils.isNotBlank(music.getMusicLyric())) {
            return;
        }
        try {
            String lyric = queryLyric(music.getId());
            if (StringUtils.isNotBlank(lyric)) {
                music.setMusicLyric(lyric);
                AppleDownloadTrace.info("歌词补齐成功：{}（{} 字符）", music.getMusicName(), lyric.length());
            } else {
                AppleDownloadTrace.info("歌词为空：{}（未配置 mediaUserToken / 无歌词权限 / 该曲无歌词，不影响下载）",
                        music.getMusicName());
            }
        } catch (Exception e) {
            log.warn("apple 歌词补齐失败（不影响下载）：{} - {}", music.getMusicName(), e.getMessage(), e);
        }
    }

    // ---------------------------------------------------------------- 下载

    /**
     * apple 下载文件保留方式，配置项 {@code plug.apple.download.keepmode}
     * <p>下载位置统一走全局 {@code system.download.path}（wrapper 不能下载，没必要再单独配目录）。
     * 默认「仅转码」：下载回来的 m4a 会被转成 flac/mp3 后删除中间产物；
     * 选「仅原始（不转码）」时一律保留 apple 原生的 m4a。</p>
     *
     * @return 保留方式，配置为空或非法时回落「仅转码」
     */
    public AppleKeepMode getDownloadKeepMode() {
        return AppleKeepMode.from(SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE));
    }

    @Override
    public List<Music> getAlbumSongByAlbumsId(String albumsId) {
        Album album = queryAlbumById(albumsId);
        return album == null || album.getMusics() == null ? new ArrayList<>() : album.getMusics();
    }

    /**
     * 播放用下载信息：把清单（m3u8）与解密密钥一起返回，前端自己解析播放
     * <p>以前这里只回一句「不提供单条直链」，前端拿不到任何东西。现在把
     * {@link AppleStreamUtils#resolve} 的解析结果摊平到 {@code url} + {@code otherData}：</p>
     * <ul>
     *     <li>{@code url}：选中音频流的清单地址（hls.js / Safari 原生 HLS 直接加载这个）；</li>
     *     <li>{@code otherData.masterM3u8 / playlistM3u8}：清单原文，含 {@code EXT-X-STREAM-INF}
     *         （BANDWIDTH/CODECS → 音质档位）、{@code EXT-X-MAP}（init 段）、{@code EXT-X-KEY}（密钥引用）、
     *         以及每个分片的地址/Range；</li>
     *     <li>{@code otherData.contentKey / decryptionKey / keys}：密钥，base64 原文 + 32 位 hex
     *         + 每把密钥覆盖的分片数（Apple 会出现一条流中途换密钥，只有主密钥解不全）；</li>
     *     <li>{@code otherData.segments}：分片清单 JSON，自己拉流解密的播放器按它拼 init + 分片；</li>
     *     <li>{@code otherData.decryptedUrl}：服务端解密直链（{@code <audio src>} 能直接播的兜底）。</li>
     * </ul>
     * <p><b>能不能在浏览器里直接听</b>：alac / atmos 是 SAMPLE-AES(cbcs) + FairPlay，
     * wrapper 只给 ctx/state 模板，密钥不是 16 字节，浏览器侧没有可用的解密路径，
     * 这种情况请看 {@code playHint} 用 {@code decryptedUrl}；AAC(cenc) 那档才有 hex 密钥可用。</p>
     *
     * @param downloadInfo 下载任务（只用 downloadMusicId 与档位）
     * @return 播放信息；清单解析失败时 url 回退到服务端解密直链
     */
    @Override
    public DownloadUrlResult getDownloadUrl(DownloadInfo downloadInfo) {
        DownloadUrlResult result = new DownloadUrlResult();
        HashMap<String, String> otherData = new HashMap<>();
        result.setOtherData(otherData);

        PlugBrType br = downloadInfo == null ? null : PlugBrType.findById(downloadInfo.getDownloadBrType());
        if (br != null) {
            result.setPlugBrTypeId(br.getId());
            result.setBit(String.valueOf(br.getBit()));
        }
        String adamId = downloadInfo == null ? null : downloadInfo.getDownloadMusicId();
        if (StringUtils.isBlank(adamId)) {
            result.setErrorMsg("adamId 为空，无法解析 apple 播放清单");
            return result;
        }
        String quality = br == null ? null : br.getValue();
        otherData.put("adamId", adamId);
        otherData.put("quality", StringUtils.defaultString(quality));

        //服务端解密直链：浏览器 <audio> 能直接吃，也是清单解析失败时的兜底
        String decryptedUrl = "/api/plug/apple/stream/decrypted?adamId=" + adamId
                + (StringUtils.isBlank(quality) ? "" : "&quality=" + quality);
        otherData.put("decryptedUrl", decryptedUrl);
        otherData.put("encryptedUrl", "/api/plug/apple/stream/encrypted?adamId=" + adamId
                + (StringUtils.isBlank(quality) ? "" : "&quality=" + quality));

        long start = System.nanoTime();
        AppleStreamUtils.StreamPlan plan;
        try {
            plan = AppleStreamUtils.resolve(adamId, quality);
        } catch (Exception e) {
            long cost = (System.nanoTime() - start) / 1_000_000L;
            log.warn("apple 播放清单解析失败，adamId={}，quality={}，耗时 {}ms：{}", adamId, quality, cost, e.getMessage(), e);
            result.setUrl(decryptedUrl);
            otherData.put("urlType", "PROGRESSIVE");
            otherData.put("resolveCostMs", String.valueOf(cost));
            result.setErrorMsg("清单解析失败（" + e.getMessage() + "），已回退服务端解密直链 decryptedUrl");
            return result;
        }
        long cost = (System.nanoTime() - start) / 1_000_000L;

        String playlistUrl = StringUtils.defaultString(plan.getPlaylistUrl());
        boolean hasPlaylist = StringUtils.isNotBlank(playlistUrl);
        //有清单地址就给清单地址（前端 HLS 播放器直接加载），没有只能用解密直链
        result.setUrl(hasPlaylist ? playlistUrl : decryptedUrl);
        otherData.put("urlType", hasPlaylist ? "HLS" : "PROGRESSIVE");
        otherData.put("resolveCostMs", String.valueOf(cost));
        otherData.put("playlistSource", StringUtils.defaultString(plan.getPlaylistSource()));

        //音质：codec + 采样率/位深（alac 无损与高解析在清单里同名，真实档位看这两个值）
        otherData.put("codec", StringUtils.defaultString(plan.getCodec()));
        otherData.put("alacBitDepth", plan.getAlacBitDepth() == null ? "" : String.valueOf(plan.getAlacBitDepth()));
        otherData.put("alacSampleRate", plan.getAlacSampleRate() == null ? "" : String.valueOf(plan.getAlacSampleRate()));
        otherData.put("requestedQuality", StringUtils.defaultString(plan.getRequestedQuality()));

        //清单：地址 + 原文（主清单与媒体清单都带上，前端自己解析，不用再请求一次）
        otherData.put("playlistUrl", playlistUrl);
        otherData.put("initUrl", StringUtils.defaultString(plan.getInitUrl()));
        otherData.put("masterM3u8", StringUtils.defaultString(plan.getMasterM3u8()));
        otherData.put("playlistM3u8", StringUtils.defaultString(plan.getPlaylistM3u8()));
        otherData.put("variants", JSONArray.toJSONString(plan.getVariants()));

        //密钥：base64 原文、32 位 hex、每把密钥覆盖的分片（中途换密钥时前端要逐片解）
        otherData.put("keyMethod", StringUtils.defaultString(plan.getKeyMethod()));
        otherData.put("keyUri", StringUtils.defaultString(plan.getKeyUri()));
        otherData.put("contentKey", StringUtils.defaultString(plan.getContentKey()));
        otherData.put("decryptionKey", StringUtils.defaultString(plan.getDecryptionKey()));
        otherData.put("keyPrefetch", String.valueOf(plan.isKeyPrefetch()));
        otherData.put("keyMulti", String.valueOf(plan.isKeyMulti()));
        otherData.put("keyTemplateAvailable", String.valueOf(plan.isKeyTemplateAvailable()));
        otherData.put("keyIsKid", String.valueOf(plan.isKeyIsKid()));
        otherData.put("encryptionChecked", String.valueOf(plan.isEncryptionChecked()));
        otherData.put("keys", JSONArray.toJSONString(plan.getKeys()));
        otherData.put("encryption", plan.getEncryption() == null ? "" : JSONObject.toJSONString(plan.getEncryption()));

        //分片：前端要自己拉流/解密时按这个列表拼 init + 分片
        otherData.put("segments", JSONArray.toJSONString(plan.getSegments()));
        otherData.put("segmentCount", String.valueOf(plan.getSegments().size()));
        otherData.put("totalBytes", String.valueOf(plan.getTotalBytes()));

        otherData.put("notes", plan.getNotes() == null ? "" : String.join("；", plan.getNotes()));
        otherData.put("playHint", playHint(plan));
        log.info("apple 播放信息返回：adamId={}，quality={}，实际 codec={}，{} bit/{} Hz，清单={}，"
                        + "keyMethod={}，有 hex 密钥={}，分片 {} 个，解析耗时 {}ms",
                adamId, quality, plan.getCodec(), plan.getAlacBitDepth(), plan.getAlacSampleRate(),
                hasPlaylist ? "有" : "无", plan.getKeyMethod(),
                StringUtils.isNotBlank(plan.getDecryptionKey()), plan.getSegments().size(), cost);
        return result;
    }

    /**
     * 给前端的播放方式提示：说清这条流能不能在浏览器里直接用清单 + 密钥解出来
     *
     * @param plan 流计划
     * @return 一句人话
     */
    private String playHint(AppleStreamUtils.StreamPlan plan) {
        String method = StringUtils.defaultString(plan.getKeyMethod());
        boolean noKey = StringUtils.isBlank(method) || "NONE".equalsIgnoreCase(method);
        if (noKey) {
            return "这条流未加密，url（playlistUrl）直接交给播放器即可";
        }
        boolean cbcs = plan.getEncryption() != null && "cbcs".equalsIgnoreCase(plan.getEncryption().getScheme());
        boolean fairplay = plan.isKeyTemplateAvailable() || cbcs
                || (plan.getContentKey() != null && plan.getContentKey().length() > 64);
        if (fairplay) {
            return "SAMPLE-AES(cbcs) + FairPlay：密钥是 ctx/state 模板，不是 16 字节，浏览器侧无法用清单+密钥解，"
                    + "请用 decryptedUrl（服务端已解密）；分片地址在 segments，自建解密需按模板逐样本解";
        }
        if (plan.isKeyIsKid()) {
            return "decryptionKey 与 init 里 tenc 的 KID 相同，这是密钥编号不是内容密钥，解出来是噪声，请用 decryptedUrl";
        }
        if (StringUtils.isBlank(plan.getDecryptionKey())) {
            return "没换到 contentKey，检查 wrapper /key 与登录态；先用 decryptedUrl 兜底";
        }
        return "cenc(AES-CTR)：decryptionKey 是 32 位 hex，可交给支持 CENC 的播放器按分片解密；"
                + "浏览器 <audio> 不能直接播密文，明文请用 decryptedUrl";
    }

    /**
     * 覆盖基类下载流程：自己解析清单、解密、落盘、按需转码
     * <p>为什么不用基类的「拿 URL → DownloadUtils.download」：</p>
     * <ul>
     *     <li>alac/atmos 是 cbcs + FairPlay，密钥不是可交给 ffmpeg 的十六进制串，
     *         只能按样本在进程内解；</li>
     *     <li>一条歌 20 个分片、可能中途换密钥，压不成一个静态 URL；</li>
     *     <li>绕回 HTTP 还得再拷一份 36MB 的临时文件，纯浪费。</li>
     * </ul>
     * <p>封面、歌词、标签、阿里云同步仍然复用基类的
     * {@link com.sqmusicplus.v3.plug.base.hander.SearchHanderAbstract#afterAudioSaved}
     * （内部调 {@code saveArtisImage} / {@code saveAlbumImageAndTag} / {@code extracted}）。</p>
     */
    @Override
    public void dnonloadAndSaveToFile(DownloadInfo downloadInfo, SearchHander searchHander) {
        String musicName = downloadInfo.getDownloadMusicname();
        try (AppleDownloadTrace trace = AppleDownloadTrace.start(downloadInfo.getDownloadMusicId(), musicName)) {
            boolean success = false;
            try {
                logDownloadContext(downloadInfo);

                AppleDownloadTrace.stage("准备落盘路径与元数据");
                long prepareStart = System.nanoTime();
                DownloadTarget target = prepareDownloadTarget(downloadInfo, searchHander);
                //Apple 详情接口不能带 include=lyrics（会 400），歌词走独立接口取；
                //下载链路在这里补一次，否则基类 extracted() 看不到歌词，不会落 .lrc、标签里也没歌词
                fillLyricForDownload(target.getMusic());
                File m4a = target.getFile();
                AppleDownloadTrace.mark("路径/元数据准备", prepareStart);
                AppleDownloadTrace.info("目标文件：{}（已存在={}，{} 字节）", m4a.getAbsolutePath(), m4a.exists(),
                        m4a.exists() ? m4a.length() : 0);

                //落盘格式必须先定：它决定「什么文件才算已经下过」，只看 m4a 会把 flac/mp3 配置永久跳过
                AppleKeepMode keepMode = AppleKeepMode.from(
                        SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE));
                AppleTranscodeMode transcodeMode = AppleTranscodeMode.from(
                        SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_DOWNLOAD_TRANSCODE));
                AppleDownloadTrace.info("落盘配置：keepMode={}（{}），transcodeMode={}（{}），候选最终格式={}",
                        keepMode, keepMode.getDescribe(), transcodeMode, transcodeMode.getDescribe(),
                        candidateExtensions(keepMode, transcodeMode));
                if (skipWhenExists(target, keepMode, transcodeMode)) {
                    success = true;
                    return;
                }
                PlugBrType br = PlugBrType.findById(downloadInfo.getDownloadBrType());
                if (br == null) {
                    throw new RuntimeException("未知的下载音质档位：" + downloadInfo.getDownloadBrType());
                }
                Long duration = target.getMusic() == null ? null : target.getMusic().getMusicDuration();
                AppleDownloadTrace.info("下载档位：id={}，value={}，type={}，bit={}，期望时长={}ms",
                        br.getId(), br.getValue(), br.getType(), br.getBit(), duration);

                //已经有 m4a 但配置要 flac/mp3：本地换壳就够，不必再拉一遍分片解密
                File reused = reuseExistingM4a(target, br, keepMode, transcodeMode);
                if (reused != null) {
                    target.setFile(reused);
                    AppleDownloadTrace.stage("写标签/封面/歌词");
                    long tagStart = System.nanoTime();
                    afterAudioSaved(target, downloadInfo, searchHander, reused);
                    AppleDownloadTrace.mark("标签/封面/歌词", tagStart);
                    success = true;
                    return;
                }

                AppleAudioFetcher.FetchResult fetched = AppleAudioFetcher.fetch(
                        downloadInfo.getDownloadMusicId(), br, duration);
                File audioFile;
                try {
                    AppleDownloadTrace.stage("落盘与转码");
                    long storeStart = System.nanoTime();
                    audioFile = AppleTranscodeUtils.store(fetched.getFile(), m4a,
                            br.getBit() == null ? 2000 : br.getBit(), fetched.getPlan().getCodec(),
                            keepMode, transcodeMode);
                    AppleDownloadTrace.mark("落盘与转码", storeStart);
                } finally {
                    //fetch 出来的临时文件要么被移走、要么已被 store 处理掉
                    if (fetched.getFile().exists()) {
                        SafeFileUtil.safeDelete(fetched.getFile());
                        AppleDownloadTrace.debug("清理 fetch 临时文件：{}", fetched.getFile().getName());
                    }
                }
                target.setFile(audioFile);
                AppleDownloadTrace.info("下载落盘完成：{}，{} 字节（{}MB），容器后缀 .{}",
                        audioFile.getAbsolutePath(), audioFile.length(), audioFile.length() / 1024 / 1024,
                        extensionOf(audioFile.getName()));

                AppleDownloadTrace.stage("写标签/封面/歌词");
                long tagStart = System.nanoTime();
                afterAudioSaved(target, downloadInfo, searchHander, audioFile);
                AppleDownloadTrace.mark("标签/封面/歌词", tagStart);

                success = true;
            } catch (Exception e) {
                log.error("apple 下载失败：{} - {}，adamId={}，档位={}", musicName, e.getMessage(),
                        downloadInfo.getDownloadMusicId(), downloadInfo.getDownloadBrType(), e);
                throw new RuntimeException(musicName + " 下载失败：" + e.getMessage(), e);
            } finally {
                AppleDownloadTrace.summary(success);
            }
        }
    }

    /**
     * 打一条下载上下文：这条日志之后的所有行都能和具体的歌/档位/配置对上
     *
     * @param downloadInfo 下载记录
     */
    private void logDownloadContext(DownloadInfo downloadInfo) {
        AppleDownloadTrace.info("================ apple 下载任务开始 ================");
        AppleDownloadTrace.info("歌曲：adamId={}，名称={}，歌手={}，专辑={}",
                downloadInfo.getDownloadMusicId(), downloadInfo.getDownloadMusicname(),
                downloadInfo.getDownloadArtistname(), downloadInfo.getDownloadAlbumname());
        AppleDownloadTrace.info("任务：gid={}，插件={}，springBean={}，重试次数={}，有声书={}",
                downloadInfo.getDownloadGid(), downloadInfo.getDownloadPlugName(), downloadInfo.getSpringName(),
                downloadInfo.getDownloadRetryNum(), downloadInfo.getAudioBook());

        String keepMode = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE);
        String transcode = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_DOWNLOAD_TRANSCODE);
        String existSkip = SqConfigCache.getSqConfigValue(SetConfigEnum.SYSTEM_FILE_EXIST_NOT_DOWNLOAD);
        AppleDownloadTrace.info("配置：keepmode={}（{}），transcode={}（{}），存在不下载={}",
                keepMode, AppleKeepMode.from(keepMode), transcode, AppleTranscodeMode.from(transcode), existSkip);

        String mediaToken = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_MEDIAUSERTOKEN);
        String token = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_TOKEN);
        AppleDownloadTrace.info("凭证：mediaUserToken={}，token={}，wrapper={}",
                StringUtils.isBlank(mediaToken) ? "未配置" : AppleDownloadTrace.secret("mediaUserToken", mediaToken),
                StringUtils.isBlank(token) ? "未配置" : AppleDownloadTrace.secret("token", token),
                WrapperLiteApiUtils.resolveApiUrl());

        AppleDownloadTrace.info("运行环境：线程={}（virtual={}），处理器={}，临时目录={}，可用空间={}MB",
                Thread.currentThread().getName(), Thread.currentThread().isVirtual(),
                Runtime.getRuntime().availableProcessors(), DownloadUtils.getProgramTempDir().getAbsolutePath(),
                DownloadUtils.getProgramTempDir().getUsableSpace() / 1024 / 1024);
    }

    /**
     * 取文件名后缀
     *
     * @param fileName 文件名
     * @return 后缀（不含点），没有则返回空串
     */
    private String extensionOf(String fileName) {
        int idx = fileName == null ? -1 : fileName.lastIndexOf('.');
        return idx > 0 ? fileName.substring(idx + 1) : "";
    }

    /**
     * 已存在且开了「存在不下载」时直接跳过
     * <p>判据不能只看 m4a：配置成 flac/mp3 时，目录里那份 m4a 是历史遗留（或上一轮失败留下的残骸），
     * 只要它存在就跳过，用户永远等不到 flac/mp3——这就是「选了转码却一直是 m4a」的直接原因。
     * 所以这里按<b>配置算出来的最终格式</b>逐个检查，而且文件本身要能被认成正常音频。</p>
     *
     * @param target    下载目标
     * @param keepMode  保留方式
     * @param mode      转码配置
     * @return true 表示跳过
     */
    private boolean skipWhenExists(DownloadTarget target, AppleKeepMode keepMode, AppleTranscodeMode mode) {
        String notDownload = SqConfigCache.getSqConfigValue(SetConfigEnum.SYSTEM_FILE_EXIST_NOT_DOWNLOAD);
        if (!Boolean.parseBoolean(notDownload)) {
            return false;
        }
        for (String ext : candidateExtensions(keepMode, mode)) {
            File file = AppleTranscodeUtils.finalFile(target.getFile(), ext);
            if (file == null || !file.isFile()) {
                continue;
            }
            if (isUsableAudio(file, ext)) {
                log.info("歌曲{}---->已存在不下载（{}，{} 字节）", target.getBaseMusicName(),
                        file.getName(), file.length());
                AppleDownloadTrace.info("命中「存在不下载」：{}，{} 字节（{}MB），格式 .{}",
                        file.getAbsolutePath(), file.length(), file.length() / 1024 / 1024, ext);
                return true;
            }
            //存在但结构不对（早期标签写入把 moov/mdat 写坏的那批），不能当成已下载
            AppleDownloadTrace.warn("文件存在但不可用，按未下载处理：{}（{} 字节）", file.getAbsolutePath(),
                    file.length());
        }
        return false;
    }

    /**
     * 配置下可能落盘的后缀集合
     * <p>「自动」模式要等清单解析出 codec 才知道是 flac 还是 mp3，跳过判断发生在下载前，
     * 所以两个都算候选；两者都不在就说明这轮确实没下过。</p>
     *
     * @param keepMode 保留方式
     * @param mode     转码配置
     * @return 候选后缀
     */
    private List<String> candidateExtensions(AppleKeepMode keepMode, AppleTranscodeMode mode) {
        if (keepMode == null || keepMode == AppleKeepMode.ORIGINAL) {
            return List.of("m4a");
        }
        if (mode == null || mode == AppleTranscodeMode.NONE) {
            return List.of("m4a");
        }
        switch (mode) {
            case FLAC:
                return List.of("flac");
            case MP3:
                return List.of("mp3");
            case AUTO:
                //无损与多声道（alac / atmos / ac3）→ flac，有损（aac 系）→ mp3
                return List.of("flac", "mp3");
            default:
                return List.of("m4a");
        }
    }

    /**
     * 判断一个已存在的文件是不是能用的音频
     * <p>m4a 走 box 解析（有 moov、stsd 不是 enca），flac/mp3 只看文件头魔数；
     * 都只读几 KB，不会为了判断存在而把 200MB 读一遍。</p>
     *
     * @param file 待判断文件
     * @param ext  后缀
     * @return true 表示可用
     */
    private boolean isUsableAudio(File file, String ext) {
        if (file == null || !file.isFile() || file.length() < MIN_USABLE_AUDIO_BYTES) {
            return false;
        }
        if ("m4a".equalsIgnoreCase(ext)) {
            try {
                AppleDownloadValidator.Info info = AppleDownloadValidator.readInfo(file);
                String entry = info.getSampleEntry();
                if (!info.isHasMoov() || StringUtils.isBlank(entry)) {
                    AppleDownloadTrace.warn("m4a 体检失败：没有 moov 或 stsd 为空（{}）", file.getName());
                    return false;
                }
                if ("enca".equals(entry) || "encv".equals(entry) || "drms".equals(entry)) {
                    AppleDownloadTrace.warn("m4a 体检失败：stsd 还是加密 entry {}（{}）", entry, file.getName());
                    return false;
                }
                return true;
            } catch (Exception e) {
                AppleDownloadTrace.warn("m4a 体检异常（{}）：{}", file.getName(), e.getMessage());
                return false;
            }
        }
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            byte[] head = in.readNBytes(4);
            if (head.length < 4) {
                return false;
            }
            if ("flac".equalsIgnoreCase(ext)) {
                return head[0] == 'f' && head[1] == 'L' && head[2] == 'a' && head[3] == 'C';
            }
            if (head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
                return true;
            }
            //没有 ID3 的裸 mp3：0xFF 0xEx 帧同步
            return (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
        } catch (Exception e) {
            AppleDownloadTrace.warn("读取文件头失败（{}）：{}", file.getName(), e.getMessage());
            return false;
        }
    }

    /**
     * 已经有 m4a、但配置要 flac/mp3 时，本地转码复用，不重新下载
     * <p>编码器从 m4a 的 stsd sample entry 反推（alac / mp4a / ac-3 / ec-3），
     * 不用再解析一次清单。转码失败返回 null，调用方照常下载。</p>
     *
     * @param target    下载目标
     * @param br        档位（只用于 mp3 码率参考）
     * @param keepMode  保留方式
     * @param mode      转码配置
     * @return 转码产物；不需要 / 失败返回 null
     */
    private File reuseExistingM4a(DownloadTarget target, PlugBrType br,
                                  AppleKeepMode keepMode, AppleTranscodeMode mode) {
        if (keepMode == AppleKeepMode.ORIGINAL || mode == AppleTranscodeMode.NONE) {
            return null;
        }
        File m4a = target.getFile();
        if (m4a == null || !m4a.isFile() || m4a.length() < MIN_USABLE_AUDIO_BYTES) {
            return null;
        }
        String entry;
        try {
            AppleDownloadValidator.Info info = AppleDownloadValidator.readInfo(m4a);
            if (!info.isHasMoov()) {
                return null;
            }
            Long expected = target.getMusic() == null ? null : target.getMusic().getMusicDuration();
            long fileDuration = info.getDurationMs();
            if (expected != null && expected > 0 && fileDuration > 0) {
                long tolerance = Math.max(5_000L, expected / 50L);
                if (Math.abs(fileDuration - expected) > tolerance) {
                    AppleDownloadTrace.warn("已存在的 m4a 时长对不上（文件 {}ms，元数据 {}ms），不参与复用，重新下载：{}",
                            fileDuration, expected, m4a.getName());
                    return null;
                }
            }
            entry = info.getSampleEntry();
        } catch (Exception e) {
            AppleDownloadTrace.warn("已存在的 m4a 结构异常（{}），不参与复用：{}", m4a.getName(), e.getMessage());
            return null;
        }
        String codec = AppleTranscodeUtils.codecOfSampleEntry(entry);
        int bit = br == null || br.getBit() == null ? 256 : br.getBit();
        return AppleTranscodeUtils.convertExisting(m4a, target.getFile(), bit, codec, keepMode, mode);
    }


    @Override
    public ArrayList<DownloadInfo> downloadAlbum(String albumsId, PlugBrType brType, List<String> artists, Boolean isAudioBook, String albumName) {
        List<Music> musiclist = getAlbumSongByAlbumsId(albumsId);
        ArrayList<DownloadInfo> downloadEntities = new ArrayList<>();
        musiclist.forEach(md -> {
            if (isAudioBook) {
                md.setMusicAlbum(albumName).setMusicArtists(artists);
            }
            DownloadInfo downloadInfo = super.musicToDownloadInfo(md, brType, isAudioBook);
            if (downloadInfo != null) {
                downloadEntities.add(downloadInfo);
            }
        });
        return downloadEntities;
    }

    @Override
    public List<DownloadInfo> downloadArtistAllSong(String artistId, PlugBrType brType) {
        return downloadArtistAllAlbum(artistId, brType);
    }

    @Override
    public List<DownloadInfo> downloadArtistAllAlbum(String artistId, PlugBrType brType) {
        ArrayList<DownloadInfo> downloadInfos = new ArrayList<>();
        List<Album> albumsByArtist = getAlbumsByArtist(artistId);
        List<String> collect = albumsByArtist.stream().map(e -> e.getAlbumId()).collect(Collectors.toList());
        collect.forEach(e->downloadInfos.addAll(downloadAlbum(e,brType,null,false,null)));
        return downloadInfos;
    }

    // ================================ 节点取值工具 ================================

    /**
     * 取关系节点对象（含 data / next），没有返回 null
     */
    private JSONObject relationship(JSONObject node, String name) {
        if (node == null) {
            return null;
        }
        JSONObject relationships = node.getJSONObject("relationships");
        return relationships == null ? null : relationships.getJSONObject(name);
    }

    /**
     * 取关系节点里的 data 数组，没有返回 null
     */
    private JSONArray relationshipData(JSONObject node, String name) {
        JSONObject rel = relationship(node, name);
        return rel == null ? null : rel.getJSONArray("data");
    }

    /**
     * 取关系节点里第一条资源，没有返回 null
     */
    private JSONObject firstRelationship(JSONObject node, String name) {
        JSONArray data = relationshipData(node, name);
        if (data == null || data.isEmpty()) {
            return null;
        }
        return data.getJSONObject(0);
    }

    /**
     * 取关系节点里第一条资源的 id
     */
    private String relationshipId(JSONObject node, String name) {
        JSONObject first = firstRelationship(node, name);
        return first == null ? null : first.getString("id");
    }

    /**
     * 歌手名：attributes.name 为主，个别接口只在 attributes.artistName 里给
     */
    private String artistName(JSONObject artistNode) {
        if (artistNode == null) {
            return null;
        }
        JSONObject attributes = artistNode.getJSONObject("attributes");
        if (attributes == null) {
            return null;
        }
        String name = attributes.getString("name");
        return StringUtils.isBlank(name) ? attributes.getString("artistName") : name;
    }

    /**
     * 封面地址：attributes.artwork.url，{w}/{h} 占位符补成 800
     */
    private String artworkUrl(JSONObject attributes) {
        if (attributes == null) {
            return null;
        }
        JSONObject artwork = attributes.getJSONObject("artwork");
        if (artwork == null) {
            return null;
        }
        String url = artwork.getString("url");
        if (StringUtils.isBlank(url)) {
            return null;
        }
        return url.replace("{w}", "800").replace("{h}", "800");
    }

    /**
     * 取编辑文案：standard 为主，没有就用 short
     */
    private String editorialNote(JSONObject attributes, String key) {
        if (attributes == null) {
            return null;
        }
        JSONObject editorialNotes = attributes.getJSONObject("editorialNotes");
        if (editorialNotes == null) {
            return null;
        }
        String note = editorialNotes.getString(key);
        return StringUtils.isBlank(note) ? editorialNotes.getString("short") : note;
    }

    private Integer defaultInt(Integer value, int defaultValue) {
        return value == null ? defaultValue : value;
    }

    /**
     * apple 的流派标签（genreNames）转 List
     *
     * @param attributes 歌曲属性节点
     * @return 标签列表，没标签时返回空列表
     */
    private List<String> toTags(JSONObject attributes) {
        List<String> tags = new ArrayList<>();
        if (attributes == null) {
            return tags;
        }
        JSONArray genreNames = attributes.getJSONArray("genreNames");
        if (genreNames == null) {
            return tags;
        }
        for (int i = 0; i < genreNames.size(); i++) {
            String name = genreNames.getString(i);
            if (StringUtils.isNotBlank(name)) {
                tags.add(name.trim());
            }
        }
        return tags;
    }


}
