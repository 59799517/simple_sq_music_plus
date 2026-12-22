//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiAppLoginClient;
// import com.sqmusicplus.v3.plug.qishui.util.XGorgon;
// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.extern.slf4j.Slf4j;

// import java.nio.charset.StandardCharsets;
// import java.util.ArrayList;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;

// /**
//  * 汽水音乐 App 端纯请求登录自测
//  * <p>
//  * 默认只跑离线用例（参数加密、cookie 解析、手机号校验）；加 {@code -Dqishui.login.live=true}
//  * 后额外探测一次发码接口协议（用占位号 13000000000，正常应返回业务错误码而非下发验证码）；
//  * 传 {@code -Dqishui.login.mobile=... -Dqishui.login.code=...} 时执行真实短信登录并把拿到的
//  * App sessionid 写库/打印，不打印完整 sessionid。
//  * </p>
//  */
// @Slf4j
// public class QishuiAppLoginTest {

//     private static final List<String> FAILS = new ArrayList<>();
//     private static int passed = 0;

//     public static void main(String[] args) {
//         log.info("=== QishuiAppLoginTest ===");
//         testXorHex();
//         testExtractSessionid();
//         testSignedHeaders();
//         testPerInstallIdentity();
//         testFriendlyDescription();
//         testInvalidMobile();
//         testLiveProbe();
//         testRealSmsLogin();
//         log.info("passed=" + passed + ", failed=" + FAILS.size());
//         if (!FAILS.isEmpty()) {
//             FAILS.forEach(f -> log.info("FAIL: " + f));
//             System.exit(1);
//         }
//         log.info("QISHUI APP LOGIN TEST OK");
//     }

//     private static void testXorHex() {
//         String actual = QishuiAppLoginClient.xorHex("13800138000");
//         check("xorHex mobile", "34363d353534363d353535".equals(actual), actual);
//         check("xorHex code", "343736313033".equals(QishuiAppLoginClient.xorHex("123456")),
//                 QishuiAppLoginClient.xorHex("123456"));
//         check("xorHex empty", "".equals(QishuiAppLoginClient.xorHex("")), QishuiAppLoginClient.xorHex(""));
//         check("xorHex utf8", QishuiAppLoginClient.xorHex("密码a").length() == 14,
//                 QishuiAppLoginClient.xorHex("密码a"));
//         //真机 2026-12-18 sms_login 抓包样本：code/mobile 都 XOR(0x05)+hex
//         check("xorHex live code 9122", "3c343737".equals(QishuiAppLoginClient.xorHex("9122")),
//                 QishuiAppLoginClient.xorHex("9122"));
//         check("xorHex live mobile", "2e3d33343d3035373c353c3d3c36".equals(
//                         QishuiAppLoginClient.xorHex("+8618502909893")),
//                 QishuiAppLoginClient.xorHex("+8618502909893"));
//     }

//     private static void testExtractSessionid() {
//         check("extractSessionid basic",
//                 "abc123".equals(QishuiAppLoginClient.extractSessionid("sessionid=abc123; Path=/; HttpOnly")),
//                 QishuiAppLoginClient.extractSessionid("sessionid=abc123; Path=/; HttpOnly"));
//         check("extractSessionid mixed",
//                 "sid2".equals(QishuiAppLoginClient.extractSessionid("a=1, sessionid=sid2; Domain=.qishui.com")),
//                 QishuiAppLoginClient.extractSessionid("a=1, sessionid=sid2; Domain=.qishui.com"));
//         check("extractSessionid absent",
//                 QishuiAppLoginClient.extractSessionid("passport_csrf_token=zzz; Path=/") == null,
//                 "not-null");
//     }

//     /**
//      * SDK 形态请求头：缺 sdk-version / 用 okhttp UA 会被服务端判成非 SDK 调用（error_code=14）
//      */
//     private static void testSignedHeaders() {
//         String query = "passport-sdk-version=60651&request_from_account_sdk=1&is_from_ttaccountsdk=1";
//         Map<String, String> form = new LinkedHashMap<>();
//         form.put("mobile", "13800138000");
//         form.put("mix_mode", "1");
//         byte[] body = QishuiAppLoginClient.encodeForm(form).getBytes(StandardCharsets.UTF_8);
//         long ts = 1700000000L;
//         Map<String, String> h = QishuiAppLoginClient.signedHeaders(query, body, ts, ts * 1000L);
//         check("header UA is App UA", h.get("User-Agent") != null
//                 && h.get("User-Agent").startsWith("com.luna.music/100220030"), String.valueOf(h.get("User-Agent")));
//         check("header sdk-version=2", "2".equals(h.get("sdk-version")), String.valueOf(h.get("sdk-version")));
//         check("header X-Khronos=ts", String.valueOf(ts).equals(h.get("X-Khronos")), String.valueOf(h.get("X-Khronos")));
//         check("header X-SS-REQ-TICKET=nowMs", String.valueOf(ts * 1000L).equals(h.get("X-SS-REQ-TICKET")),
//                 String.valueOf(h.get("X-SS-REQ-TICKET")));
//         String stub = h.get("X-SS-STUB") == null ? "" : h.get("X-SS-STUB");
//         check("header X-SS-STUB is 32-char upper hex", stub.matches("[0-9A-F]{32}"), stub);
//         check("header X-Gorgon matches XGorgon.gorgon", XGorgon.gorgon(query, ts, body).equals(h.get("X-Gorgon")),
//                 String.valueOf(h.get("X-Gorgon")));
//         check("header X-Gorgon starts with 8404", h.get("X-Gorgon").startsWith("8404"), h.get("X-Gorgon"));
//         check("body form encoding", "mobile=13800138000&mix_mode=1".equals(new String(body, StandardCharsets.UTF_8)),
//                 new String(body, StandardCharsets.UTF_8));
//     }

//     /**
//      * 每台部署独立设备身份：16 位数字、同一进程内稳定、device_id 与 iid 不同、cdid 为 UUID 形态
//      */
//     private static void testPerInstallIdentity() {
//         String d1 = QishuiAppLoginClient.perInstall("device_id", 16);
//         String d2 = QishuiAppLoginClient.perInstall("device_id", 16);
//         String i1 = QishuiAppLoginClient.perInstall("iid", 16);
//         check("device_id 16 digits", d1.matches("[1-9]\\d{15}"), d1);
//         check("device_id stable", d1.equals(d2), d1 + " vs " + d2);
//         check("iid differs from device_id", !d1.equals(i1), d1 + " vs " + i1);
//         String cdid = QishuiAppLoginClient.perInstallCdid();
//         check("cdid uuid shape", cdid.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), cdid);
//     }

//     private static void testFriendlyDescription() {
//         String d7 = QishuiAppLoginClient.friendlyDescription(7, "访问太频繁，请稍后再试");
//         check("friendly 7 mentions risk limit", d7.contains("风控限流") && d7.contains("访问太频繁"), d7);
//         String d16 = QishuiAppLoginClient.friendlyDescription(16, "该应用无权限");
//         check("friendly 16 points to sms login", d16.contains("短信验证码"), d16);
//         check("friendly 0 keeps origin", "ok".equals(QishuiAppLoginClient.friendlyDescription(0, "ok")),
//                 QishuiAppLoginClient.friendlyDescription(0, "ok"));
//     }

//     private static void testInvalidMobile() {
//         QishuiConfig config = new QishuiConfig();
//         QishuiAppLoginClient.LoginResult r1 = QishuiAppLoginClient.sendSmsCode(config, "");
//         check("sendSmsCode blank mobile fails", r1 != null && !r1.isSuccess()
//                 && StringUtils.isNotBlank(r1.getDescription()), String.valueOf(r1));
//         QishuiAppLoginClient.LoginResult r2 = QishuiAppLoginClient.sendSmsCode(config, "12345");
//         check("sendSmsCode bad format fails", r2 != null && !r2.isSuccess()
//                 && "手机号格式不正确".equals(r2.getDescription()), String.valueOf(r2));
//         QishuiAppLoginClient.LoginResult r3 = QishuiAppLoginClient.smsLogin(config, "13800138001", "");
//         check("smsLogin blank code fails", r3 != null && !r3.isSuccess(), String.valueOf(r3));
//     }

//     /**
//      * 协议探测：占位号 13000000000 发码。预期服务端进入业务层并返回 1003/1206 等业务错误
//      * （证明无需手机 SDK 头/设备环境即可调用），而不是 2156 DID_EMPTY 之类的协议错误。
//      */
//     private static void testLiveProbe() {
//         if (!Boolean.getBoolean("qishui.login.live")) {
//             log.info("skip live probe (set -Dqishui.login.live=true to enable)");
//             return;
//         }
//         QishuiConfig config = new QishuiConfig();
//         config.setPcApi("https://api.qishui.com");
//         QishuiAppLoginClient.LoginResult r = QishuiAppLoginClient.sendSmsCode(config, "13000000000");
//         log.info("live probe send_code: success=" + r.isSuccess() + " message=" + r.getMessage()
//                 + " errorCode=" + r.getErrorCode() + " description=" + r.getDescription());
//         boolean protocolOk = r.getRaw() != null
//                 && r.getErrorCode() != 2156
//                 && !(r.getDescription() != null && r.getDescription().contains("DID_EMPTY"));
//         check("live send_code reaches business layer", protocolOk, String.valueOf(r));
//     }

//     /**
//      * 真实短信登录：需 -Dqishui.login.mobile / -Dqishui.login.code
//      */
//     private static void testRealSmsLogin() {
//         String mobile = System.getProperty("qishui.login.mobile");
//         String code = System.getProperty("qishui.login.code");
//         if (StringUtils.isBlank(mobile) || StringUtils.isBlank(code)) {
//             log.info("skip real sms login (set -Dqishui.login.mobile & -Dqishui.login.code)");
//             return;
//         }
//         QishuiConfig config = new QishuiConfig();
//         config.setPcApi("https://api.qishui.com");
//         QishuiAppLoginClient.LoginResult r = QishuiAppLoginClient.smsLogin(config, mobile, code);
//         log.info("real sms login: success=" + r.isSuccess() + " message=" + r.getMessage()
//                 + " errorCode=" + r.getErrorCode() + " description=" + r.getDescription()
//                 + " sessionid=" + mask(r.getSessionid()));
//         check("real sms login ok", r.isSuccess() && StringUtils.isNotBlank(r.getSessionid()),
//                 r.getErrorCode() + "/" + r.getDescription());
//         if (r.isSuccess() && StringUtils.isNotBlank(r.getSessionid())) {
//             QishuiAppLoginClient.saveAppSessionid(r);
//         }
//     }

//     private static String mask(String sid) {
//         if (StringUtils.isBlank(sid)) {
//             return "";
//         }
//         return sid.substring(0, Math.min(8, sid.length())) + "...";
//     }

//     private static void check(String name, boolean ok, String detail) {
//         if (ok) {
//             passed++;
//             log.info("PASS " + name);
//         } else {
//             FAILS.add(name + " -> " + detail);
//             log.info("FAIL " + name + " -> " + detail);
//         }
//     }
// }
