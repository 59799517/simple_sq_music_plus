//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.enums.QishuiDownloadMode;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import lombok.extern.slf4j.Slf4j;
// import org.springframework.boot.context.properties.bind.BindResult;
// import org.springframework.boot.context.properties.bind.Bindable;
// import org.springframework.boot.context.properties.bind.Binder;
// import org.springframework.boot.env.YamlPropertySourceLoader;
// import org.springframework.core.env.ConfigurableEnvironment;
// import org.springframework.core.env.PropertySource;
// import org.springframework.core.env.StandardEnvironment;
// import org.springframework.core.io.ClassPathResource;
// import org.springframework.test.util.ReflectionTestUtils;

// import java.util.HashMap;
// import java.util.List;
// import java.util.Map;

// /**
//  * 汽水音乐双下载通道模式自测（纯逻辑，不依赖网络）。
//  * <p>
//  * 覆盖：
//  * <ol>
//  *     <li>{@link QishuiDownloadMode#from(String)} 的值/别名/默认值解析</li>
//  *     <li>{@link QishuiConfig#downloadMode()} 的数据库优先 + yml 兜底 + 默认 auto</li>
//  *     <li>{@link QishuiHander#getDownloadModeStatus()} 状态输出结构完整</li>
//  *     <li>android 模式在「无 App sessionid」时短路报错，不静默回落 Web</li>
//  * </ol>
//  * </p>
//  * <pre>
//  * java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *      com.sqmusicplus.v3.plug.qishui.QishuiDownloadModeTest
//  * </pre>
//  */
// @Slf4j
// public class QishuiDownloadModeTest {

//     private static int passed = 0;
//     private static int failed = 0;

//     public static void main(String[] args) {
//         log.info("===== 汽水音乐双下载通道模式自测开始 =====");

//         testEnumFrom();
//         testConfigResolution();
//         testStatusMap();
//         testAndroidShortCircuit();

//         log.info("===== 结果：通过 {} / 失败 {} =====", passed, failed);
//         if (failed > 0) {
//             System.exit(1);
//         }
//     }

//     private static void testEnumFrom() {
//         check(QishuiDownloadMode.from("android") == QishuiDownloadMode.ANDROID, "android -> ANDROID");
//         check(QishuiDownloadMode.from("app") == QishuiDownloadMode.ANDROID, "app 别名 -> ANDROID");
//         check(QishuiDownloadMode.from("ANDROID") == QishuiDownloadMode.ANDROID, "大小写不敏感");
//         check(QishuiDownloadMode.from("pc") == QishuiDownloadMode.PC, "pc -> PC");
//         check(QishuiDownloadMode.from("web") == QishuiDownloadMode.PC, "web 别名 -> PC");
//         check(QishuiDownloadMode.from("auto") == QishuiDownloadMode.AUTO, "auto -> AUTO");
//         check(QishuiDownloadMode.from(null) == QishuiDownloadMode.AUTO, "null -> AUTO");
//         check(QishuiDownloadMode.from("  ") == QishuiDownloadMode.AUTO, "空白 -> AUTO");
//         check(QishuiDownloadMode.from("unknown") == QishuiDownloadMode.AUTO, "未知值 -> AUTO");
//     }

//     private static void testConfigResolution() {
//         QishuiConfig config = loadConfig();
//         check(config != null, "yml 配置可加载");
//         if (config == null) {
//             return;
//         }
//         clearDbMode();
//         check(config.downloadMode() == QishuiDownloadMode.AUTO, "yml downloadMode=auto 未被数据库覆盖时生效");

//         config.setDownloadMode("pc");
//         check(config.downloadMode() == QishuiDownloadMode.PC, "直接改 config 的 yml 值为 pc 生效");

//         config.setDownloadMode("android");
//         SqConfig dbConfig = new SqConfig();
//         dbConfig.setConfigKey(SetConfigEnum.PLUG_QISHUI_DOWNLOAD_MODE.getKey());
//         dbConfig.setConfigValue("pc");
//         SqConfigCache.sqConfigMap.put(SetConfigEnum.PLUG_QISHUI_DOWNLOAD_MODE.getKey(), dbConfig);
//         check(config.downloadMode() == QishuiDownloadMode.PC, "数据库配置项覆盖 yml 值");

//         clearDbMode();
//         check(config.downloadMode() == QishuiDownloadMode.ANDROID, "移除数据库配置后回落 yml 值 android");
//     }

//     private static void testStatusMap() {
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             check(false, "状态测试前置：配置加载");
//             return;
//         }
//         clearDbMode();
//         config.setDownloadMode("auto");
//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);

//         Map<String, Object> status = hander.getDownloadModeStatus();
//         check("auto".equals(status.get("mode")), "状态包含当前 mode=auto");
//         check(status.get("describe") != null, "状态包含 describe");
//         check(status.containsKey("appSessionReady"), "状态包含 appSessionReady");
//         check("sms".equals(status.get("loginMode")), "状态包含 loginMode=sms");
//         check(status.containsKey("webLoginReady"), "状态包含 webLoginReady");
//         Object available = status.get("available");
//         check(available instanceof Map, "状态包含可选模式列表");
//         if (available instanceof Map) {
//             Map<?, ?> modes = (Map<?, ?>) available;
//             check(modes.containsKey("auto") && modes.containsKey("android") && modes.containsKey("pc"),
//                     "可选模式含 auto/android/pc 三项");
//         }
//     }

//     private static void testAndroidShortCircuit() {
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             check(false, "短路测试前置：配置加载");
//             return;
//         }
//         clearDbMode();
//         //无 App sessionid 且未短信登录 → android 模式应直接报错，不发起网络请求
//         config.setDownloadMode("android");
//         config.setAppSessionid("");
//         if (SqConfigCache.sqConfigMap.containsKey(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID.getKey())) {
//             SqConfigCache.sqConfigMap.get(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID.getKey()).setConfigValue("");
//         }
//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);

//         DownloadInfo info = new DownloadInfo();
//         info.setDownloadBrType("");
//         info.setDownloadMusicId("6704970602068838402");
//         DownloadUrlResult result = hander.getDownloadUrl(info);
//         check(result != null, "android 短路返回非空结果");
//         if (result != null) {
//             check(!org.springframework.util.StringUtils.hasText(result.getUrl()), "android 短路不带音源地址");
//             check(result.getErrorMsg() != null && result.getErrorMsg().contains("安卓通道"),
//                     "android 短路错误提示包含「安卓通道」");
//         }
//     }

//     private static void clearDbMode() {
//         SqConfigCache.sqConfigMap.remove(SetConfigEnum.PLUG_QISHUI_DOWNLOAD_MODE.getKey());
//     }

//     private static QishuiConfig loadConfig() {
//         try {
//             ConfigurableEnvironment environment = new StandardEnvironment();
//             List<PropertySource<?>> sources = new YamlPropertySourceLoader()
//                     .load("application-qishui", new ClassPathResource("application-qishui.yml"));
//             for (PropertySource<?> source : sources) {
//                 environment.getPropertySources().addLast(source);
//             }
//             BindResult<QishuiConfig> bindResult = Binder.get(environment)
//                     .bind("qishui", Bindable.of(QishuiConfig.class));
//             return bindResult.isBound() ? bindResult.get() : null;
//         } catch (Exception e) {
//             log.error("读取 application-qishui.yml 失败", e);
//             return null;
//         }
//     }

//     private static void check(boolean condition, String name) {
//         if (condition) {
//             passed++;
//             log.info("  [OK] {}", name);
//         } else {
//             failed++;
//             log.error("  [FAIL] {}", name);
//         }
//     }
// }
