//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiAppLoginClient;
// import lombok.extern.slf4j.Slf4j;

// /**
//  * 汽水音乐 App 端发短信验证码探针（用于定时重试，直到上游风控解除能正确发码）。
//  *
//  * <p>用法（-D 传手机号，默认 18502909893）：</p>
//  * <pre>
//  *   java -Dqishui.probe.mobile=18502909893 \
//  *        -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *        com.sqmusicplus.v3.plug.qishui.QishuiSendCodeProbe
//  * </pre>
//  *
//  * <p>退出码（便于 shell 定时脚本判断）：</p>
//  * <ul>
//  *     <li>0 = 发码成功（error_code=0 / success）</li>
//  *     <li>2 = 上游风控限流（error_code=7 访问太频繁），需稍后重试</li>
//  *     <li>1 = 其他失败（网络/协议/参数错误）</li>
//  * </ul>
//  */
// @Slf4j
// public class QishuiSendCodeProbe {

//     public static void main(String[] args) {
//         String mobile = System.getProperty("qishui.probe.mobile", "18502909893");
//         QishuiConfig config = new QishuiConfig();
//         log.info("=== 发码探测开始 mobile={} ===", mask(mobile));
//         QishuiAppLoginClient.LoginResult r = QishuiAppLoginClient.sendSmsCode(config, mobile);
//         boolean limited = r != null && r.getErrorCode() == 7;
//         boolean ok = r != null && r.isSuccess();
//         log.info("发码探测结果: success={} errorCode={} message={} description={}",
//                 ok, r == null ? -1 : r.getErrorCode(),
//                 r == null ? "" : r.getMessage(), r == null ? "" : r.getDescription());
//         if (ok) {
//             log.info("发码成功，可以退出重试循环");
//             System.exit(0);
//         }
//         if (limited) {
//             log.warn("命中上游风控限流（error_code=7），退出码 2，请稍后重试");
//             System.exit(2);
//         }
//         log.error("发码失败（非限流），退出码 1，需排查参数/网络");
//         System.exit(1);
//     }

//     private static String mask(String mobile) {
//         if (mobile == null || mobile.length() < 7) {
//             return mobile;
//         }
//         return mobile.substring(0, 3) + "****" + mobile.substring(mobile.length() - 4);
//     }
// }
