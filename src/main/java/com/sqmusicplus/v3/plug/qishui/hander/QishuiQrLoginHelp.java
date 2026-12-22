//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.hander;

// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQr;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQrEventResult;
// import com.sqmusicplus.v3.plug.qishui.enums.QishuiQrStatus;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.extern.slf4j.Slf4j;

// import java.util.LinkedHashMap;
// import java.util.Map;

// /**
//  * @Classname QishuiQrLoginHelp
//  * @Description 汽水音乐扫码登录辅助（二维码生成与状态轮询）
//  * <p>
//  * 接口与参数完全参考 qishui-api：
//  * <ul>
//  *     <li>GET  /passport/web/get_qrcode/          获取二维码（返回 data:image/png;base64,...）</li>
//  *     <li>POST /passport/web/check_qrconnect/     轮询扫码状态（query 放 passport 参数，body 放 token 等）</li>
//  * </ul>
//  * 登录成功的标志是响应头 Set-Cookie 中出现 sessionid。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// @Slf4j
// public class QishuiQrLoginHelp {

//     private QishuiQrLoginHelp() {
//     }

//     /**
//      * 获取登录二维码
//      *
//      * @param config 插件配置
//      * @return 二维码信息；失败返回 null
//      */
//     public static QishuiQr getLoginQr(QishuiConfig config) {
//         Map<String, String> query = new LinkedHashMap<>(8);
//         query.put("passport_jssdk_version", config.getPassportJssdkVersion());
//         query.put("passport_jssdk_type", config.getPassportJssdkType());
//         query.put("is_from_ttaccountsdk", config.getPassportIsFromTtaccountSdk());
//         query.put("aid", config.getAid());
//         query.put("next", config.getPcApi());
//         query.put("need_logo", config.getPassportNeedLogo());
//         query.put("need_short_url", config.getPassportNeedShortUrl());
//         query.put("is_new_login", config.getPassportIsNewLogin());

//         QishuiRequestUtil.HttpResponse response =
//                 QishuiRequestUtil.getRaw(config, config.getGetQrCodeUrl(), query, null);
//         if (response == null) {
//             log.error("汽水音乐获取登录二维码失败：请求异常");
//             return null;
//         }
//         JSONObject json = response.json();
//         if (json == null) {
//             log.error("汽水音乐获取登录二维码失败：响应无有效 JSON，httpCode={}", response.getCode());
//             return null;
//         }
//         JSONObject data = json.getJSONObject("data");
//         if (data == null) {
//             log.error("汽水音乐获取登录二维码失败：响应缺少 data 节点");
//             return null;
//         }

//         QishuiQr qr = new QishuiQr();
//         qr.setToken(data.getString("token"));
//         qr.setQrcode(data.getString("qrcode"));
//         qr.setQrcodeIndexUrl(QishuiRequestUtil.firstNonBlank(
//                 data.getString("qrcode_index_url"), data.getString("qrcodeIndexUrl")));
//         qr.setExpireTime(data.getLong("expire_time"));
//         qr.setCopywriting(QishuiRequestUtil.firstNonBlank(
//                 data.getString("copywriting"), "请使用「抖音 APP」扫码验证"));
//         qr.setRetryCount(0);
//         normalizeQrImage(qr);
//         //轮询时需要回传首次请求下发的 Cookie
//         qr.setCookie(QishuiRequestUtil.toCookieHeader(response.getSetCookies()));
//         log.info("汽水音乐二维码获取成功，token={}，过期时间={}", qr.getToken(), qr.getExpireTime());
//         return qr;
//     }

//     /**
//      * 轮询扫码状态
//      *
//      * @param config 插件配置
//      * @param token  二维码 token
//      * @param cookie 首次获取二维码时下发的 Cookie
//      * @return 扫码结果；请求异常返回状态为 null 的结果，调用方据此重试
//      */
//     public static QishuiQrEventResult checkQrConnect(QishuiConfig config, String token, String cookie) {
//         QishuiQrEventResult result = new QishuiQrEventResult();
//         if (StringUtils.isBlank(token)) {
//             result.setQrCodeLoginEvents(QishuiQrStatus.STOP);
//             return result;
//         }
//         //query 放 passport 基础参数（对齐 qishui-api postPassportForm 的 query）
//         Map<String, String> query = new LinkedHashMap<>(8);
//         query.put("passport_jssdk_version", config.getPassportJssdkVersion());
//         query.put("passport_jssdk_type", config.getPassportJssdkType());
//         query.put("is_from_ttaccountsdk", config.getPassportIsFromTtaccountSdk());
//         query.put("aid", config.getAid());
//         query.put("iid", config.getIid());

//         //表单体放 token 等业务参数
//         Map<String, String> form = new LinkedHashMap<>(8);
//         form.put("need_logo", config.getPassportNeedLogo());
//         form.put("need_short_url", config.getPassportNeedShortUrl());
//         form.put("is_frontier", config.getPassportIsFrontier());
//         form.put("token", token);
//         form.put("is_new_login", config.getPassportIsNewLogin());
//         form.put("next", config.getPcApi());

//         Map<String, String> headers = new LinkedHashMap<>(4);
//         if (StringUtils.isNotBlank(cookie)) {
//             headers.put("Cookie", cookie);
//         }

//         QishuiRequestUtil.HttpResponse response =
//                 QishuiRequestUtil.postForm(config, config.getCheckQrConnectUrl(), query, form, headers);
//         if (response == null) {
//             //保持 qrCodeLoginEvents 为 null，调用方识别为「本次轮询失败，需要重试」
//             return result;
//         }

//         //登录成功：从 Set-Cookie 中提取 sessionid
//         String sessionid = QishuiRequestUtil.extractCookie(response.getSetCookies(), "sessionid");
//         if (StringUtils.isNotBlank(sessionid)) {
//             result.setSessionid(sessionid);
//             result.setRawCookie(QishuiRequestUtil.toCookieHeader(response.getSetCookies()));
//         }

//         JSONObject json = response.json();
//         String status = "";
//         if (json != null) {
//             JSONObject data = json.getJSONObject("data");
//             if (data != null) {
//                 status = QishuiRequestUtil.firstNonBlank(
//                         data.getString("status"), data.getString("status_code"), data.getString("statusCode"));
//             }
//             if (StringUtils.isBlank(status)) {
//                 status = json.getString("status");
//             }
//         }
//         result.setStatus(status);

//         QishuiQrStatus qrStatus = QishuiQrStatus.valueOfStatus(status);
//         if (qrStatus == QishuiQrStatus.OTHER && StringUtils.isNotBlank(sessionid)) {
//             //部分实现不返回明确 status，但已下发 sessionid，视为确认登录
//             qrStatus = QishuiQrStatus.CONFIRMED;
//         }
//         result.setQrCodeLoginEvents(qrStatus);
//         return result;
//     }

//     /**
//      * 规范化二维码图片：统一成 data url + 纯 base64 两份
//      */
//     private static void normalizeQrImage(QishuiQr qr) {
//         String qrcode = qr.getQrcode();
//         if (StringUtils.isBlank(qrcode)) {
//             return;
//         }
//         if (qrcode.startsWith("data:")) {
//             int commaIndex = qrcode.indexOf(',');
//             if (commaIndex > 0) {
//                 String meta = qrcode.substring(5, commaIndex);
//                 String mimeType = meta.split(";")[0];
//                 qr.setMimeType(StringUtils.isBlank(mimeType) ? "image/png" : mimeType);
//                 qr.setBase64Data(qrcode.substring(commaIndex + 1));
//             }
//             return;
//         }
//         if (qrcode.startsWith("http://") || qrcode.startsWith("https://")) {
//             //极少数情况返回图片地址，保持原样
//             return;
//         }
//         //裸 base64
//         qr.setMimeType("image/png");
//         qr.setBase64Data(qrcode);
//         qr.setQrcode("data:image/png;base64," + qrcode);
//     }
// }
