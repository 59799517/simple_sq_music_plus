//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.Data;
// import lombok.extern.slf4j.Slf4j;
// import okhttp3.OkHttpClient;
// import okhttp3.Request;
// import okhttp3.Response;

// import java.nio.charset.StandardCharsets;
// import java.util.LinkedHashMap;
// import java.util.Map;
// import java.util.concurrent.ConcurrentHashMap;
// import java.util.concurrent.TimeUnit;
// import java.util.regex.Matcher;
// import java.util.regex.Pattern;

// /**
//  * @Classname QishuiAppLoginClient
//  * @Description 汽水音乐 Android App 端纯请求登录（获取 App 端 sessionid）
//  * <p>
//  * 背景：{@code /luna/media_v2} 只认 Android App 客户端（aid=8478）登录签发的 sessionid；
//  * Web/PC 扫码登录拿到的是 Web 端会话，会被 {@code 1000006 ERR_REQUEST_FORBIDDEN} 拒绝。
//  * 本类复刻 App 账号 SDK（{@code com.bytedance.sdk.account}）的登录接口，纯 HTTP 拿到
//  * App 端 sessionid，无需 adb / Frida / 从手机导出：
//  * </p>
//  * <ul>
//  *     <li>发短信验证码：{@code POST /passport/mobile/send_code/}（type=3731）</li>
//  *     <li>短信验证码登录：{@code POST /passport/mobile/sms_login/}</li>
//  * </ul>
//  * <p>
//  * 参数以 2026-12-17 root 真机（汽水音乐 22.1.0 / versionCode 100220030）Frida hook
//  * {@code NetworkAdapter.executePost} 抓到的**实际请求**为准（详见 {@code QISHUI_APP_E2E.md} §13、
//  * 抓包原始数据 {@code .workbuddy/memory/qishui-sms-capture-20261217.jsonl}）：
//  * </p>
//  * <ul>
//  *     <li>域名：{@code https://beta-luna.douyin.com}（不是 api.qishui.com）</li>
//  *     <li>发码业务参数：{@code mobile=+86<11位>}（**明文带 +86 前缀，不是 XOR**）、{@code type=3731}、
//  *         {@code unbind_exist=35}、{@code mix_mode=1}、{@code auto_read=0}、
//  *         {@code account_sdk_source=app}、{@code passport_support_flow=luna_b_account,...}、
//  *         {@code is_from_iesaccountsaas=1}、{@code multi_login=1}</li>
//  *     <li>登录业务参数（2026-12-18 真机 sms_login 抓包）：{@code code}/{@code mobile} 均为
//  *         **XOR(0x05)+hex**（{@code 9122→3c343737}、{@code +8618502909893→2e3d33343d3035373c353c3d3c36}，
//  *         与发码明文不同）；另含 {@code user_api_need_combine=0}、{@code is_vcd_multi_account=0}</li>
//  *     <li>公共参数放在表单 body（{@code NetworkParams.putCommonParams} 注入），含
//  *         {@code package/charge/klink_egdi/diversion_*} 等一整套真机字段</li>
//  *     <li>请求头：App UA + {@code sdk-version: 2} + {@code x-tt-multi-sids: none} +
//  *         {@code x-tt-passport-csrf-token}；签名（X-Gorgon 等）由 TTNet native 层加，
//  *         本类用纯 Java XGorgon 0x8404 近似复刻</li>
//  * </ul>
//  * <p>
//  * 上游限制（2026-12-17 真机实测）：真机用真实设备指纹 + 全套 SDK 参数，短时间内连续发码同样返回
//  * {@code error_code=7}（响应头 {@code bd-ticket-guard-key-sign-result: 3}），证明 7 是**手机号/IP 维度**
//  * 的上游风控限流，不是参数问题；需等待风控解除、换号码或换出口网络。
//  * 汽水音乐 App 未开放账号密码登录（{@code error_code=16 该应用无权限}），已从代码中移除。
//  * </p>
//  *
//  * @Version 1.0.0
//  */
// @Slf4j
// public class QishuiAppLoginClient {

//     /** 短信验证码场景：真机 hook 抓到的登录发码 type=3731（不是旧版逆向的 24） */
//     public static final int SMS_TYPE_LOGIN = 3731;

//     /** 真机 22.1.0 发码请求 host（优先），api.qishui.com 作为兼容回落 */
//     private static final String[] HOSTS = {"https://beta-luna.douyin.com", "https://api.qishui.com"};

//     /** passport SDK 透传支持的流程清单（真机原样） */
//     private static final String PASSPORT_SUPPORT_FLOW =
//             "luna_b_account,real_name_check,captcha,force_bind_mobile,up_sms,force_mobile_login,real_name_check,verify";

//     /** 汽水音乐 Android App UA（versionCode=100220030，真实 App 形态；服务端按 UA + sdk-version 识别 SDK 调用） */
//     static final String APP_USER_AGENT = "com.luna.music/100220030 (Linux; U; Android 12; zh_CN; Redmi K30 Pro; "
//             + "Build/SKQ1.210216.001; Cronet/TTNetVersion:6b8b8cf3 2022-11-30)";

//     /** 历史 okhttp UA，仅保留常量便于对照排查，不再作为默认 UA 使用 */
//     static final String LEGACY_OKHTTP_UA = "okhttp/3.14.9";

//     private static final String FORM_CONTENT_TYPE = "application/x-www-form-urlencoded";

//     private static final Pattern SESSION_COOKIE = Pattern.compile("(?:^|[;,\\s])sessionid=([^;,\\s]+)");

//     private static final Pattern ANY_COOKIE = Pattern.compile("^\\s*([^=;\\s]+)=([^;]*)");

//     private static final long PENDING_TTL_MS = 10 * 60 * 1000L;

//     private static final Map<String, PendingLogin> PENDING = new ConcurrentHashMap<>();

//     private static volatile OkHttpClient client;

//     private QishuiAppLoginClient() {
//     }

//     // ------------------------------------------------------------------ 对外结果

//     @Data
//     public static class LoginResult {
//         /** 业务是否成功 */
//         private boolean success;
//         /** 上游 message（success/error） */
//         private String message;
//         /** 上游 error_code（成功为 0） */
//         private int errorCode;
//         /** 上游 description（失败原因） */
//         private String description;
//         /** 登录成功后的 App 端 sessionid */
//         private String sessionid;
//         /** 累积的 Cookie 头（name=value; ...） */
//         private String rawCookie;
//         /** 下次可重发验证码的秒数（send_code 成功时上游返回 retry_time，默认 60） */
//         private int retryTime;
//         /** 上游返回的完整 JSON，便于排查 */
//         private JSONObject raw;
//     }

//     @Data
//     private static class PendingLogin {
//         private String mobile;
//         private String csrfToken;
//         private String mobileTicket;
//         private final Map<String, String> cookies = new LinkedHashMap<>();
//         private long createdAt = System.currentTimeMillis();
//     }

//     // ------------------------------------------------------------------ 登录接口

//     /**
//      * 发送 App 端登录短信验证码
//      *
//      * @param config 插件配置（取 pcApi 域名，可空）
//      * @param mobile 手机号（11 位）
//      */
//     public static LoginResult sendSmsCode(QishuiConfig config, String mobile) {
//         LoginResult fail = validateMobile(mobile);
//         if (fail != null) {
//             return fail;
//         }
//         //真机 22.1.0 executePost 抓包：mobile=+86 明文、type=3731、unbind_exist=35，无 XOR
//         Map<String, String> form = new LinkedHashMap<>();
//         form.put("auto_read", "0");
//         form.put("account_sdk_source", "app");
//         form.put("passport_support_flow", PASSPORT_SUPPORT_FLOW);
//         form.put("unbind_exist", "35");
//         form.put("mix_mode", "1");
//         form.put("mobile", "+" + "86" + mobile.trim());
//         form.put("is_from_iesaccountsaas", "1");
//         form.put("multi_login", "1");
//         form.put("type", String.valueOf(SMS_TYPE_LOGIN));
//         LoginResult result = execute(config, "/passport/mobile/send_code/", form, mobile, false);
//         if (result.isSuccess()) {
//             JSONObject data = result.getRaw() == null ? null : result.getRaw().getJSONObject("data");
//             PendingLogin pending = pendingFor(mobile);
//             pending.setMobileTicket(data == null ? null : data.getString("mobile_ticket"));
//             result.setRetryTime(data == null ? 60 : data.getIntValue("retry_time", 60));
//             log.info("汽水音乐 App 端登录验证码已发送：mobile={}****{} retry={}s", mobile.substring(0, 3),
//                     mobile.substring(mobile.length() - 4), result.getRetryTime());
//         } else {
//             log.warn("汽水音乐 App 端发送验证码失败：mobile={}****{} code={} msg={}", mobile.substring(0, 3),
//                     mobile.substring(mobile.length() - 4), result.getErrorCode(), result.getDescription());
//         }
//         return result;
//     }

//     /**
//      * 短信验证码登录
//      *
//      * @param config 插件配置
//      * @param mobile 手机号
//      * @param code   短信验证码
//      */
//     public static LoginResult smsLogin(QishuiConfig config, String mobile, String code) {
//         LoginResult fail = validateMobile(mobile);
//         if (fail != null) {
//             return fail;
//         }
//         if (StringUtils.isBlank(code)) {
//             return simpleFail("请输入短信验证码");
//         }
//         //真机 22.1.0 2026-12-18 抓包确认：sms_login 的 mobile/code 都走 XOR(0x05)+hex（与 send_code 明文不同！）
//         //  code=9122 -> "3c343737"，mobile=+8618502909893 -> "2e3d33343d3035373c353c3d3c36"
//         //  默认 XOR；如需回退明文可用 -Dqishui.login.plainSmsLogin=true（一般不必）
//         boolean plain = Boolean.getBoolean("qishui.login.plainSmsLogin");
//         String plainMobile = "+" + "86" + mobile.trim();
//         Map<String, String> form = new LinkedHashMap<>();
//         form.put("code", plain ? code.trim() : xorHex(code.trim()));
//         form.put("account_sdk_source", "app");
//         form.put("passport_support_flow", PASSPORT_SUPPORT_FLOW);
//         form.put("mix_mode", "1");
//         form.put("mobile", plain ? plainMobile : xorHex(plainMobile));
//         form.put("is_from_iesaccountsaas", "1");
//         form.put("user_api_need_combine", "0");
//         form.put("multi_login", "1");
//         form.put("is_vcd_multi_account", "0");
//         PendingLogin pending = PENDING.get(mobile);
//         if (pending != null && StringUtils.isNotBlank(pending.getMobileTicket())) {
//             //部分风控场景下需要带上发码时下发的 mobile_ticket；无则不带
//             form.put("mobile_ticket", pending.getMobileTicket());
//         }
//         LoginResult result = execute(config, "/passport/mobile/sms_login/", form, mobile, true);
//         handleLoginResult(mobile, result, "短信验证码登录");
//         return result;
//     }

//     private static void handleLoginResult(String mobile, LoginResult result, String action) {
//         if (result.isSuccess() && StringUtils.isNotBlank(result.getSessionid())) {
//             //清掉待验证上下文，避免重复使用
//             PENDING.remove(mobile);
//             log.info("汽水音乐 App 端{}成功：拿到 sessionid（{}...）", action,
//                     result.getSessionid().substring(0, Math.min(8, result.getSessionid().length())));
//         } else if (result.isSuccess()) {
//             //message=success 但响应头没带 sessionid（极少见，可能是多步验证），明确提示
//             log.warn("汽水音乐 App 端{}返回成功但未在 Set-Cookie 中找到 sessionid，raw={}", action, result.getRaw());
//         } else {
//             log.warn("汽水音乐 App 端{}失败：code={} msg={}", action, result.getErrorCode(), result.getDescription());
//         }
//     }

//     /**
//      * 把登录拿到的 App 端 sessionid 写入配置（DB 优先于 yml），后续 media_v2 直接使用
//      */
//     public static void saveAppSessionid(LoginResult result) {
//         if (result == null || !result.isSuccess() || StringUtils.isBlank(result.getSessionid())) {
//             return;
//         }
//         String sid = result.getSessionid().trim();
//         //统一写 App sessionid（media_v2 凭证）与搜索 sessionid（H5 搜索/详情 Cookie），两者用同一个短信登录态
//         SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID, sid);
//         SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_SESSIONID, sid);
//         QishuiRequestUtil.syncSessionToCookieJar(sid);
//     }

//     /**
//      * 实验性：发送设备指纹预请求（/passport/dtrait/sinr/），用于验证「固化真机 badger 密文」
//      * 能否让纯 Java 请求过 bd-ticket-guard。
//      * payload 由系统属性 {@code qishui.badgerPayload} 注入（真机抓包导出的密文）；
//      * 未配置时返回 null（不发送，保持默认行为不变）。
//      */
//     public static LoginResult sendDeviceFingerprint(QishuiConfig config, String mobile, String badgerPayload) {
//         if (StringUtils.isBlank(badgerPayload)) {
//             return null;
//         }
//         Map<String, String> form = new LinkedHashMap<>();
//         form.put("badger_payload_data", badgerPayload);
//         form.put("badger_scene", "23");
//         form.put("account_sdk_source", "app");
//         form.put("multi_login", "1");
//         form.put("passport_support_flow", PASSPORT_SUPPORT_FLOW);
//         form.put("badger_signal", String.valueOf(System.currentTimeMillis()));
//         LoginResult result = execute(config, "/passport/dtrait/sinr/", form, mobile, false);
//         log.info("设备指纹预请求(sinr)结果: success={} code={} msg={}", result.isSuccess(),
//                 result.getErrorCode(), result.getDescription());
//         return result;
//     }

//     // ------------------------------------------------------------------ HTTP 执行

//     private static LoginResult execute(QishuiConfig config, String path, Map<String, String> businessForm,
//                                        String mobile, boolean loginRequest) {
//         Map<String, String> query = new LinkedHashMap<>();
//         query.put("passport-sdk-version", "60651");
//         query.put("request_from_account_sdk", "1");
//         query.put("is_from_ttaccountsdk", "1");

//         Map<String, String> form = new LinkedHashMap<>();
//         form.putAll(businessForm);
//         form.putAll(commonFormParams());

//         PendingLogin pending = pendingFor(mobile);
//         String lastErr = null;
//         for (String host : hosts(config)) {
//             try {
//                 String queryString = encodeQuery(query);
//                 String url = host + path + "?" + queryString;
//                 //自己编码 body 并原样发送：保证 X-SS-STUB / X-Gorgon 参与签名的字节与真正发出去的完全一致
//                 byte[] bodyBytes = encodeForm(form).getBytes(StandardCharsets.UTF_8);
//                 long now = System.currentTimeMillis();
//                 long ts = now / 1000L;
//                 Map<String, String> headers = signedHeaders(queryString, bodyBytes, ts, now);
//                 String csrf = pending.getCsrfToken();
//                 if (StringUtils.isNotBlank(csrf)) {
//                     headers.put("x-tt-passport-csrf-token", csrf);
//                     headers.put("Cookie", "passport_csrf_token=" + csrf);
//                 }
//                 Request.Builder reqBuilder = new Request.Builder()
//                         .url(url)
//                         .post(okhttp3.RequestBody.create(
//                                 okhttp3.MediaType.parse(FORM_CONTENT_TYPE), bodyBytes));
//                 headers.forEach(reqBuilder::addHeader);
//                 try (Response response = client().newCall(reqBuilder.build()).execute()) {
//                     String text = response.body() == null ? "" : response.body().string();
//                     //收集 Cookie（无论成功失败都保留 csrf 等）
//                     for (String sc : response.headers("Set-Cookie")) {
//                         String name = cookieName(sc);
//                         String value = cookieValue(sc);
//                         if (StringUtils.isNotBlank(name) && value != null) {
//                             pending.getCookies().put(name, value);
//                         }
//                     }
//                     String csrfNow = pending.getCookies().get("passport_csrf_token");
//                     if (StringUtils.isBlank(csrfNow)) {
//                         csrfNow = pending.getCookies().get("passport_csrf_token_default");
//                     }
//                     if (StringUtils.isNotBlank(csrfNow)) {
//                         pending.setCsrfToken(csrfNow);
//                     }
//                     LoginResult result = parse(path, text, pending);
//                     if (result.isSuccess() || response.code() < 500) {
//                         //只要上游返回了可解析业务 JSON，就认为该 host 可用，不再尝试备用 host
//                         if (StringUtils.isNotBlank(text) || response.code() == 302) {
//                             return result;
//                         }
//                     }
//                     lastErr = "HTTP " + response.code() + " 空响应";
//                 }
//             } catch (Exception e) {
//                 lastErr = e.getMessage();
//                 log.debug("汽水音乐 App 端登录请求异常[{}]: {}", host + path, e.getMessage());
//             }
//         }
//         return simpleFail(StringUtils.isBlank(lastErr) ? "请求失败（网络异常）" : "请求失败：" + lastErr);
//     }

//     private static LoginResult parse(String path, String text, PendingLogin pending) {
//         LoginResult result = new LoginResult();
//         if (StringUtils.isBlank(text)) {
//             result.setMessage("");
//             result.setDescription("");
//             result.setErrorCode(0);
//             //空响应：登录请求如果响应头已设置 sessionid 仍算成功（有些接口 302 无 body）
//             String sid = pending.getCookies().get("sessionid");
//             if (StringUtils.isNotBlank(sid) && "/passport/mobile/sms_login/".equals(path)) {
//                 result.setSuccess(true);
//                 result.setMessage("success");
//                 result.setSessionid(sid);
//                 result.setRawCookie(toCookieHeader(pending));
//             }
//             return result;
//         }
//         JSONObject json;
//         try {
//             json = JSONObject.parseObject(text);
//         } catch (Exception e) {
//             result.setMessage("error");
//             result.setErrorCode(-1);
//             result.setDescription("响应不是有效 JSON：" + (text.length() > 120 ? text.substring(0, 120) : text));
//             return result;
//         }
//         result.setRaw(json);
//         JSONObject data = json.getJSONObject("data");
//         String message = json.getString("message");
//         int errorCode = data == null ? json.getIntValue("error_code") : data.getIntValue("error_code");
//         String description = data == null ? json.getString("description") : data.getString("description");
//         if (StringUtils.isBlank(description)) {
//             description = json.getString("description");
//         }
//         result.setMessage(message);
//         result.setErrorCode(errorCode);
//         result.setDescription(friendlyDescription(errorCode, description));
//         boolean ok = "success".equalsIgnoreCase(message) || (StringUtils.isBlank(message) && errorCode == 0);
//         //如果上游在 data 里显式给了非 0 error_code，视为失败
//         if (ok && errorCode != 0) {
//             ok = false;
//         }
//         result.setSuccess(ok);
//         String sid = pending.getCookies().get("sessionid");
//         if (StringUtils.isBlank(sid) && data != null) {
//             sid = data.getString("sessionid");
//         }
//         result.setSessionid(sid);
//         if (data != null) {
//             int retry = data.getIntValue("retry_time", 0);
//             if (retry > 0) {
//                 result.setRetryTime(retry);
//             }
//         }
//         result.setRawCookie(toCookieHeader(pending));
//         return result;
//     }

//     // ------------------------------------------------------------------ 参数/加密

//     /**
//      * App 端公共参数（放在表单 body）。设备身份默认由 {@link #perInstall} 按本机部署派生
//      * （同一部署稳定、不同部署互不相同），可用系统属性 {@code qishui.deviceId} / {@code qishui.iid} /
//      * {@code qishui.cdid} / {@code qishui.channel} 覆盖。
//      */
//     private static Map<String, String> commonFormParams() {
//         //字段集合与顺序对齐真机 NetworkParams.putCommonParams 抓包（见 QISHUI_APP_E2E.md §13）
//         Map<String, String> form = new LinkedHashMap<>();
//         form.put("device_platform", "android");
//         form.put("os", "android");
//         form.put("ssmix", "a");
//         form.put("_rticket", String.valueOf(System.currentTimeMillis()));
//         form.put("cdid", prop("cdid", perInstallCdid()));
//         form.put("channel", prop("channel", "xiaomi_8478_64"));
//         form.put("aid", "8478");
//         form.put("app_name", "luna");
//         form.put("version_code", "100220030");
//         form.put("version_name", "22.0.0");
//         form.put("manifest_version_code", "100220030");
//         form.put("update_version_code", "100220030");
//         form.put("resolution", "1080*2356");
//         form.put("dpi", "440");
//         form.put("device_type", "Redmi K30 Pro");
//         form.put("device_brand", "Redmi");
//         form.put("language", "zh");
//         form.put("os_api", "31");
//         form.put("os_version", "12");
//         form.put("ac", "wifi");
//         form.put("package", "com.luna.music");
//         form.put("charge", "1");
//         form.put("device_model", "Redmi K30 Pro");
//         form.put("save_power", "0");
//         form.put("font_size", "1.15");
//         form.put("luna_apk_type", "normal_apk");
//         form.put("luna_first_launch_apk_type", "normal_apk");
//         form.put("output_device_type", "Phone");
//         form.put("diversion_channel_name", prop("diversionChannel", "qsyy_and_cl_myy_dq_sd_lx"));
//         form.put("is_car_play", "0");
//         form.put("battery", "0.75");
//         form.put("network_speed", "9152");
//         form.put("volume", "0.00");
//         form.put("hybrid_version_code", "100220030");
//         form.put("brightness", "0.55");
//         form.put("tz_name", "Asia/Shanghai");
//         form.put("tz_offset", "28800");
//         form.put("need_personal_recommend", "1");
//         form.put("diversion_category_level_two", "Xiaomi%E5%95%86%E5%BA%97");
//         form.put("is_teen_mode", "0");
//         form.put("diversion_category_level_one", "%E5%8E%82%E5%95%86%E5%95%86%E5%BA%97");
//         form.put("android_device_type", "default");
//         form.put("iid", prop("iid", perInstall("iid", 16)));
//         form.put("device_id", prop("deviceId", perInstall("device_id", 16)));
//         form.put("klink_egdi", prop("klinkEgdi", "AAJ3SAFEUAzneNw5vtfEAUKa67y5ZF_CPLNR5w8gOhBEZmZtJ9kkHZz5"));
//         return form;
//     }

//     /**
//      * 构造 App SDK 形态的请求头（可见包内单测）：
//      * App UA + {@code sdk-version: 2} + {@code X-Khronos}/{@code X-SS-STUB}/{@code X-Gorgon}/{@code X-SS-REQ-TICKET}
//      *
//      * @param queryString 实际发送的 query 串（不含 '?'）
//      * @param bodyBytes   实际发送的 body 字节
//      * @param ts          秒级时间戳（须与 X-Khronos、X-Gorgon 一致）
//      * @param nowMs       毫秒时间戳（X-SS-REQ-TICKET）
//      */
//     public static Map<String, String> signedHeaders(String queryString, byte[] bodyBytes, long ts, long nowMs) {
//         Map<String, String> headers = new LinkedHashMap<>();
//         headers.put("User-Agent", APP_USER_AGENT);
//         headers.put("sdk-version", "2");
//         //真机 executePost headers 里带 x-tt-multi-sids: none
//         headers.put("x-tt-multi-sids", "none");
//         headers.put("X-Khronos", String.valueOf(ts));
//         headers.put("X-SS-STUB", XGorgon.ssStub(bodyBytes));
//         headers.put("X-Gorgon", XGorgon.gorgon(queryString, ts, bodyBytes));
//         headers.put("X-SS-REQ-TICKET", String.valueOf(nowMs));
//         return headers;
//     }

//     /** 表单编码（与发送字节保持一致即可，服务端按 form-urlencoded 解码） */
//     public static String encodeForm(Map<String, String> form) {
//         StringBuilder sb = new StringBuilder();
//         for (Map.Entry<String, String> e : form.entrySet()) {
//             if (sb.length() > 0) {
//                 sb.append('&');
//             }
//             sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
//         }
//         return sb.toString();
//     }

//     /**
//      * 按本机部署派生稳定数字串：同一部署恒定、不同部署不同（避免所有人共用同一个被风控的设备号）
//      */
//     public static String perInstall(String salt, int len) {
//         byte[] d = sha256(salt + "|" + installSeed());
//         StringBuilder sb = new StringBuilder(len);
//         for (int i = 0; i < len; i++) {
//             int v = (d[i] & 0xff) % 10;
//             if (i == 0 && v == 0) {
//                 v = 1 + (d[i] & 0xff) % 9;
//             }
//             sb.append(v);
//         }
//         return sb.toString();
//     }

//     public static String perInstallCdid() {
//         byte[] d = sha256("cdid|" + installSeed());
//         StringBuilder hex = new StringBuilder(32);
//         for (int i = 0; i < 16; i++) {
//             hex.append(String.format("%02x", d[i] & 0xff));
//         }
//         return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16) + "-"
//                 + hex.substring(16, 20) + "-" + hex.substring(20, 32);
//     }

//     private static String installSeed() {
//         String user = System.getProperty("user.name", "u");
//         String os = System.getProperty("os.name", "") + "|" + System.getProperty("os.arch", "");
//         String host;
//         try {
//             host = java.net.InetAddress.getLocalHost().getHostName();
//         } catch (Exception e) {
//             host = "host";
//         }
//         String dir = System.getProperty("user.dir", "");
//         return user + "|" + os + "|" + host + "|" + dir;
//     }

//     private static byte[] sha256(String text) {
//         try {
//             return java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
//         } catch (Exception e) {
//             return text.getBytes(StandardCharsets.UTF_8);
//         }
//     }

//     /**
//      * 复刻 {@code com.bytedance.common.utility.StringUtils.encryptWithXor}：
//      * UTF-8 字节逐字节 XOR 0x05，再转小写十六进制。
//      */
//     public static String xorHex(String str) {
//         if (StringUtils.isBlank(str)) {
//             return "";
//         }
//         byte[] bytes = str.getBytes(StandardCharsets.UTF_8);
//         StringBuilder sb = new StringBuilder(bytes.length * 2);
//         for (byte b : bytes) {
//             int v = (b ^ 0x05) & 0xff;
//             sb.append(Character.forDigit(v >> 4, 16));
//             sb.append(Character.forDigit(v & 0x0f, 16));
//         }
//         return sb.toString();
//     }

//     private static String prop(String key, String def) {
//         String v = System.getProperty("qishui." + key);
//         return StringUtils.isBlank(v) ? def : v.trim();
//     }

//     private static String[] hosts(QishuiConfig config) {
//         //真机抓包确认 beta-luna.douyin.com 是账号 SDK 实际发码域名，优先；配置 pcApi 作为回落去重追加
//         java.util.List<String> list = new java.util.ArrayList<>();
//         for (String h : HOSTS) {
//             list.add(h);
//         }
//         String preferred = config == null ? null : config.getPcApi();
//         if (!StringUtils.isBlank(preferred)) {
//             preferred = preferred.endsWith("/") ? preferred.substring(0, preferred.length() - 1) : preferred;
//             if (!list.contains(preferred)) {
//                 list.add(preferred);
//             }
//         }
//         return list.toArray(new String[0]);
//     }

//     private static String encodeQuery(Map<String, String> query) {
//         StringBuilder sb = new StringBuilder();
//         for (Map.Entry<String, String> e : query.entrySet()) {
//             if (sb.length() > 0) {
//                 sb.append('&');
//             }
//             sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
//         }
//         return sb.toString();
//     }

//     private static String enc(String s) {
//         try {
//             return java.net.URLEncoder.encode(s == null ? "" : s, "UTF-8");
//         } catch (Exception e) {
//             return s == null ? "" : s;
//         }
//     }

//     // ------------------------------------------------------------------ Cookie 工具

//     private static PendingLogin pendingFor(String mobile) {
//         long now = System.currentTimeMillis();
//         PENDING.entrySet().removeIf(e -> now - e.getValue().getCreatedAt() > PENDING_TTL_MS);
//         return PENDING.computeIfAbsent(mobile, m -> {
//             PendingLogin p = new PendingLogin();
//             p.setMobile(m);
//             return p;
//         });
//     }

//     private static String cookieName(String setCookie) {
//         if (StringUtils.isBlank(setCookie)) {
//             return null;
//         }
//         Matcher m = ANY_COOKIE.matcher(setCookie);
//         return m.find() ? m.group(1).trim() : null;
//     }

//     private static String cookieValue(String setCookie) {
//         if (StringUtils.isBlank(setCookie)) {
//             return null;
//         }
//         Matcher m = ANY_COOKIE.matcher(setCookie);
//         return m.find() ? m.group(2).trim() : null;
//     }

//     private static String toCookieHeader(PendingLogin pending) {
//         StringBuilder sb = new StringBuilder();
//         for (Map.Entry<String, String> e : pending.getCookies().entrySet()) {
//             if (StringUtils.isBlank(e.getValue())) {
//                 continue;
//             }
//             if (sb.length() > 0) {
//                 sb.append("; ");
//             }
//             sb.append(e.getKey()).append('=').append(e.getValue());
//         }
//         return sb.toString();
//     }

//     /** 从 Set-Cookie 文本里提取 sessionid（供外部验证/测试用） */
//     public static String extractSessionid(String setCookieText) {
//         if (StringUtils.isBlank(setCookieText)) {
//             return null;
//         }
//         Matcher m = SESSION_COOKIE.matcher(setCookieText);
//         return m.find() ? m.group(1).trim() : null;
//     }

//     // ------------------------------------------------------------------ 杂项

//     private static LoginResult validateMobile(String mobile) {
//         if (StringUtils.isBlank(mobile)) {
//             return simpleFail("请输入手机号");
//         }
//         String m = mobile.trim();
//         if (!m.matches("1[3-9]\\d{9}")) {
//             return simpleFail("手机号格式不正确");
//         }
//         return null;
//     }

//     /**
//      * 把上游 error_code 翻译成用户能照着处理的提示（原始 description 仍保留在 raw 里）
//      */
//     public static String friendlyDescription(int errorCode, String description) {
//         String origin = description == null ? "" : description;
//         switch (errorCode) {
//             case 7:
//                 return origin + "（当前出口 IP/设备已被上游风控限流，换手机号/设备号都无效，需等待风控解除或更换出口网络）";
//             case 16:
//                 return origin + "（上游未开放该登录方式；汽水音乐 App 仅支持短信验证码登录）";
//             case 14:
//                 return origin + "（请求未被识别为官方 SDK 调用）";
//             default:
//                 return origin;
//         }
//     }

//     private static LoginResult simpleFail(String msg) {
//         LoginResult r = new LoginResult();
//         r.setSuccess(false);
//         r.setErrorCode(-1);
//         r.setMessage("error");
//         r.setDescription(msg);
//         return r;
//     }

//     private static OkHttpClient client() {
//         if (client == null) {
//             synchronized (QishuiAppLoginClient.class) {
//                 if (client == null) {
//                     client = new OkHttpClient.Builder()
//                             .connectTimeout(15, TimeUnit.SECONDS)
//                             .readTimeout(20, TimeUnit.SECONDS)
//                             .writeTimeout(20, TimeUnit.SECONDS)
//                             .followRedirects(false)
//                             .followSslRedirects(false)
//                             .build();
//                 }
//             }
//         }
//         return client;
//     }
// }
