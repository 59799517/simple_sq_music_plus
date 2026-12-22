//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiAppLoginClient;
// import lombok.extern.slf4j.Slf4j;

// /**
//  * 验证：纯 Java 复用真机抓包的 badger token，先发 sinr 再发码，能否过 bd-ticket-guard。
//  *
//  * <p>用法：</p>
//  * <pre>
//  *   java -Dqishui.probe.mobile=17742256838 -Dqishui.badgerPayload=&lt;token&gt; \
//  *        -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *        com.sqmusicplus.v3.plug.qishui.QishuiTokenReplayProbe
//  * </pre>
//  */
// @Slf4j
// public class QishuiTokenReplayProbe {

//     public static void main(String[] args) {
//         String mobile = System.getProperty("qishui.probe.mobile", "17742256838");
//         String token = System.getProperty("qishui.badgerPayload", "");
//         QishuiConfig config = new QishuiConfig();

//         log.info("=== token 重放验证开始 mobile={} tokenLen={} ===", mobile, token.length());

//         // 第一步：带真机 token 发 sinr（模拟"缓存回传"）
//         if (token.length() > 100) {
//             QishuiAppLoginClient.LoginResult sinr =
//                     QishuiAppLoginClient.sendDeviceFingerprint(config, mobile, token);
//             log.info("sinr 结果: success={} code={} msg={}",
//                     sinr == null ? "null" : sinr.isSuccess(),
//                     sinr == null ? -1 : sinr.getErrorCode(),
//                     sinr == null ? "" : sinr.getMessage());
//         } else {
//             log.warn("未提供 token，跳过 sinr");
//         }

//         // 第二步：发码，看是否过风控
//         QishuiAppLoginClient.LoginResult r = QishuiAppLoginClient.sendSmsCode(config, mobile);
//         log.info("发码结果: success={} errorCode={} message={} description={}",
//                 r == null ? "null" : r.isSuccess(),
//                 r == null ? -1 : r.getErrorCode(),
//                 r == null ? "" : r.getMessage(),
//                 r == null ? "" : r.getDescription());
//         if (r != null && r.isSuccess()) {
//             log.info(">>> 结论：纯 Java 带 token 重放【成功过风控】");
//         } else if (r != null && r.getErrorCode() == 7) {
//             log.warn(">>> 结论：仍 error_code=7，token 重放不足以过风控");
//         } else {
//             log.error(">>> 结论：其他失败，需排查");
//         }
//     }
// }
