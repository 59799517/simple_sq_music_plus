//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
// import com.sqmusicplus.v3.plug.entity.Music;
// import com.sqmusicplus.v3.plug.entity.PlugSearchMusicResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchResult;
// import com.sqmusicplus.v3.plug.entity.SearchKeyData;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import com.sqmusicplus.v3.utils.StringUtils;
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

// import java.io.File;
// import java.nio.charset.StandardCharsets;
// import java.nio.file.Files;
// import java.util.HashMap;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.concurrent.ExecutorService;
// import java.util.concurrent.Executors;
// import java.util.regex.Matcher;
// import java.util.regex.Pattern;

// /**
//  * PC/Web 下载通道真实取链探针。
//  * <p>
//  * 强制 {@code downloadMode=pc}（纯 H5 + Web Cookie，不碰 App sessionid / 手机），
//  * 搜索免费曲 → 取链 → 校验拿到的是 Web 通道整曲地址（audition=false）。
//  * 用于验证「双模式切换」里的 PC 通道确实可用。
//  * </p>
//  * <pre>
//  * java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *      com.sqmusicplus.v3.plug.qishui.QishuiPcModeProbe [免费曲关键词]
//  * </pre>
//  */
// @Slf4j
// public class QishuiPcModeProbe {

//     private static final String DEFAULT_KEYWORD = "仙剑奇侠志";

//     public static void main(String[] args) throws Exception {
//         String keyword = args.length > 0 ? args[0] : DEFAULT_KEYWORD;
//         log.info("===== PC/Web 通道真实取链探针，关键词={} =====", keyword);

//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             log.error("配置加载失败");
//             return;
//         }
//         //强制 PC 模式：无 App sessionid 时回落 H5 免费音源
//         config.setDownloadMode("pc");
//         config.setAppSessionid("");

//         String cookie = readCookie();
//         if (StringUtils.isBlank(cookie)) {
//             log.error("未读取到 Web Cookie（qishui-session.txt），PC 通道需要 Web 登录态");
//             return;
//         }
//         String sessionid = extractSessionid(cookie);
//         prepareCache(cookie, sessionid);

//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);
//         ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
//         ReflectionTestUtils.setField(hander, "executorService", executor);

//         log.info("当前生效模式={}，Web 登录={}", config.downloadMode().getValue(), QishuiRequestUtilProbe.hasLogin());

//         //搜索
//         SearchKeyData keyData = new SearchKeyData();
//         keyData.setSearchkey(keyword);
//         keyData.setPlugName("qishui");
//         keyData.setPageIndex(1);
//         keyData.setPageSize(20);
//         PlugSearchResult<PlugSearchMusicResult> search = hander.querySongByName(keyData);
//         List<PlugSearchMusicResult> records = search == null ? null : search.getRecords();
//         if (records == null || records.isEmpty()) {
//             log.error("搜索无结果");
//             executor.shutdownNow();
//             return;
//         }
//         PlugSearchMusicResult first = records.get(0);
//         String trackId = first.getId();
//         log.info("命中曲目：id={} name={}", trackId, first.getName());

//         //取链（PC 模式）
//         DownloadInfo info = new DownloadInfo();
//         info.setDownloadMusicId(trackId);
//         info.setDownloadBrType("");
//         DownloadUrlResult result = hander.getDownloadUrl(info);
//         executor.shutdownNow();

//         if (result == null || StringUtils.isBlank(result.getUrl())) {
//             log.error("PC 通道取链失败：{}", result == null ? "null" : result.getErrorMsg());
//             return;
//         }
//         String source = result.getOtherData() == null ? "" : result.getOtherData().get("source");
//         String audition = result.getOtherData() == null ? "" : result.getOtherData().get("audition");
//         String quality = result.getOtherData() == null ? "" : result.getOtherData().get("quality");
//         log.info("PC 通道取链成功：source={} audition={} quality={}", source, audition, quality);
//         log.info("URL 前缀={}", result.getUrl().substring(0, Math.min(90, result.getUrl().length())));
//         if (!"false".equalsIgnoreCase(audition)) {
//             log.warn("该曲在 PC/Web 通道只拿到试听片段（audition={}）——免费曲应为 false", audition);
//         }
//         log.info("===== PC/Web 通道探针完成 =====");
//     }

//     /** 仅用于打印登录态，避免依赖具体工具类可见性 */
//     private static class QishuiRequestUtilProbe {
//         static boolean hasLogin() {
//             try {
//                 String sid = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_SESSIONID);
//                 return StringUtils.isNotBlank(sid);
//             } catch (Exception e) {
//                 return false;
//             }
//         }
//     }

//     private static void prepareCache(String cookie, String sessionid) {
//         Map<String, String> values = new LinkedHashMap<>();
//         for (SetConfigEnum item : SetConfigEnum.values()) {
//             if (item.getKey().startsWith("plug.qishui.") || item.getKey().startsWith("system.")) {
//                 values.put(item.getKey(), "");
//             }
//         }
//         values.put(SetConfigEnum.PLUG_QISHUI_OPEN.getKey(), "true");
//         values.put(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_COOKIE.getKey(), cookie);
//         values.put(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), sessionid);
//         values.put(SetConfigEnum.PLUG_QISHUI_DOWNLOAD_MODE.getKey(), "pc");
//         HashMap<String, SqConfig> cache = new HashMap<>();
//         for (Map.Entry<String, String> e : values.entrySet()) {
//             SqConfig sq = new SqConfig();
//             sq.setConfigKey(e.getKey());
//             sq.setConfigValue(e.getValue());
//             cache.put(e.getKey(), sq);
//         }
//         SqConfigCache.setSqConfigMap(cache);
//     }

//     private static String readCookie() {
//         for (String path : new String[]{"qishui-session.txt", "D:/code/simple_sq_musuc_plus/qishui-session.txt"}) {
//             File file = new File(path);
//             if (!file.isFile()) continue;
//             try {
//                 for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
//                     if (line.startsWith("cookie=")) return line.substring("cookie=".length()).trim();
//                 }
//             } catch (Exception e) {
//                 log.warn("读取 {} 失败：{}", path, e.getMessage());
//             }
//         }
//         return null;
//     }

//     private static String extractSessionid(String cookie) {
//         if (cookie == null) return "";
//         Matcher m = Pattern.compile("(?:^|;\\s*)sessionid=([^;]+)").matcher(cookie);
//         return m.find() ? m.group(1).trim() : "";
//     }

//     private static QishuiConfig loadConfig() {
//         try {
//             ConfigurableEnvironment env = new StandardEnvironment();
//             List<PropertySource<?>> sources = new YamlPropertySourceLoader()
//                     .load("application-qishui", new ClassPathResource("application-qishui.yml"));
//             for (PropertySource<?> s : sources) env.getPropertySources().addLast(s);
//             BindResult<QishuiConfig> r = Binder.get(env).bind("qishui", Bindable.of(QishuiConfig.class));
//             return r.isBound() ? r.get() : null;
//         } catch (Exception e) {
//             log.error("配置加载失败", e);
//             return null;
//         }
//     }
// }
