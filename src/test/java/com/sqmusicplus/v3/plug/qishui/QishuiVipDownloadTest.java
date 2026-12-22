//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.alibaba.fastjson2.JSONArray;
// import com.alibaba.fastjson2.JSONObject;
// import com.alibaba.fastjson2.JSONWriter;
// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.PlugBrType;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiAudioDecryptor;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiMediaV2Client;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiSpadeDecryptor;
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
// import java.net.URI;
// import java.net.http.HttpClient;
// import java.net.http.HttpRequest;
// import java.net.http.HttpResponse;
// import java.nio.charset.StandardCharsets;
// import java.nio.file.Files;
// import java.nio.file.Path;
// import java.time.Duration;
// import java.util.ArrayList;
// import java.util.HashMap;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.concurrent.ExecutorService;
// import java.util.concurrent.Executors;
// import java.util.regex.Matcher;
// import java.util.regex.Pattern;

// /**
//  * 汽水音乐「VIP 曲目完整下载」端到端自测（走生产代码路径）
//  * <p>
//  * 验证目标：VIP 专享曲目在 H5 通道只拿到试听片段时，插件能自动走「App media_v2 纯 Java 取链」
//  * 拿到整曲 / 无损音源并完成下载与解密（全程短信登录的 App sessionid，不依赖手机 / Frida / 扫码）。
//  * </p>
//  * <p>
//  * 跑法（需先通过短信登录拿到 App sessionid，或通过系统属性传入）：
//  * <pre>
//  * java -Dqishui.app.sessionid=... -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *      com.sqmusicplus.v3.plug.qishui.QishuiVipDownloadTest [关键词]
//  * </pre>
//  * 流程：
//  * <ol>
//  *     <li>h5 搜索（{@code POST /luna/h5/search/track?device_platform=web}）挑一首 VIP 专享曲；</li>
//  *     <li>基线确认：h5 详情 {@code /luna/h5/track_v2} 只返回试听片段（video_duration &lt; 全曲时长）；</li>
//  *     <li>走生产入口 {@link QishuiHander#getDownloadUrl(DownloadInfo)}（请求无损档）：
//  *         h5 试听 → 自动走 media_v2 纯 Java 取链 → 返回完整档位；</li>
//  *     <li>下载密文 → {@link QishuiAudioDecryptor} 用 spade_a 解密；</li>
//  *     <li>ffprobe 校验解密后的音频是整曲（时长≈曲目时长，明显长于 h5 试听片段）。</li>
//  * </ol>
//  * 报告写入 {@code target/qs-vip/vip-report.json}。
//  * </p>
//  */
// @Slf4j
// public class QishuiVipDownloadTest {

//     private static final String DEFAULT_KEYWORD = "倒带";

//     public static void main(String[] args) throws Exception {
//         String keyword = args.length > 0 ? args[0] : DEFAULT_KEYWORD;
//         File workDir = new File("target/qs-vip");
//         if (!workDir.exists() && !workDir.mkdirs()) {
//             log.error("创建输出目录失败：{}", workDir.getAbsolutePath());
//             return;
//         }
//         JSONObject report = new JSONObject();
//         report.put("keyword", keyword);

//         // ---------------- 0. 配置 + 登录态（模拟插件运行期） ----------------
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             log.error("application-qishui.yml 绑定失败");
//             return;
//         }
//         config.setAppSessionid(System.getProperty("qishui.app.sessionid", ""));
//         String fullCookie = readCookie();
//         if (fullCookie == null || fullCookie.isBlank()) {
//             log.error("读取 qishui-session.txt 的 cookie 失败（Web 登录态）");
//             return;
//         }
//         String sessionid = extractSessionid(fullCookie);
//         String appSessionid = QishuiMediaV2Client.resolveAppSessionid(config);
//         if (appSessionid == null || appSessionid.isBlank()) {
//             log.error("未配置 App 端 sessionid（请先短信登录或 -Dqishui.app.sessionid=... 传入）");
//             return;
//         }
//         prepareLoginConfigCache(fullCookie, sessionid, appSessionid);
//         QishuiHander hander = newQishuiHander(config);
//         log.info("===== 0. 配置就绪：sessionid={} appSessionid={} =====", sessionid, appSessionid);
//         log.info("hasLogin={}", QishuiRequestUtil.hasLogin());

//         HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

//         // ---------------- 1. h5 搜索，挑一首 VIP 专享曲 ----------------
//         log.info("===== 1. h5 搜索关键词={} =====", keyword);
//         String searchUrl = "https://api.qishui.com/luna/h5/search/track?device_platform=web";
//         JSONObject searchBody = new JSONObject();
//         searchBody.put("q", keyword);
//         searchBody.put("cursor", "0");
//         searchBody.put("search_id", "");
//         searchBody.put("search_method", "track");
//         searchBody.put("from_search_id", "");
//         searchBody.put("search_scene", "");
//         HttpRequest searchReq = HttpRequest.newBuilder(URI.create(searchUrl))
//                 .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
//                 .header("Content-Type", "application/json")
//                 .header("Cookie", fullCookie)
//                 .timeout(Duration.ofSeconds(20))
//                 .POST(HttpRequest.BodyPublishers.ofString(searchBody.toJSONString(), StandardCharsets.UTF_8))
//                 .build();
//         HttpResponse<String> searchResp = http.send(searchReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
//         JSONObject searchJson = JSONObject.parseObject(searchResp.body());
//         JSONObject picked = pickVipTrack(searchJson);
//         if (picked == null) {
//             log.error("搜索无结果或没有 VIP 曲目：http={}", searchResp.statusCode());
//             return;
//         }
//         String trackId = picked.getString("id");
//         String trackName = picked.getString("name");
//         long trackDurationMs = picked.getLongValue("duration");
//         JSONObject li = picked.getJSONObject("label_info");
//         log.info("选中 VIP 曲目：trackId={} name={} duration={}s only_vip_playable={}",
//                 trackId, trackName, trackDurationMs / 1000,
//                 li == null ? null : li.getBoolean("only_vip_playable"));
//         report.put("search", kv("url", searchUrl, "body", searchBody.toJSONString(),
//                 "trackId", trackId, "name", trackName, "durationMs", trackDurationMs,
//                 "onlyVipPlayable", li == null ? null : li.getBoolean("only_vip_playable")));

//         // ---------------- 2. 基线：h5 详情只给试听片段 ----------------
//         Map<String, String> detailQuery = new LinkedHashMap<>(2);
//         detailQuery.put("track_id", trackId);
//         detailQuery.put("device_platform", "web");
//         JSONObject h5Detail = QishuiRequestUtil.get(config, config.getTrackDetailUrl(), detailQuery);
//         double h5VideoDurationSec = 0d;
//         if (h5Detail != null && h5Detail.getJSONObject("track_player") != null) {
//             JSONObject vm = parseVideoModel(h5Detail.getJSONObject("track_player").getString("video_model"));
//             h5VideoDurationSec = vm == null ? 0d : vm.getDoubleValue("video_duration");
//         }
//         log.info("===== 2. h5 基线：track_v2 音源时长={}s / 全曲 {}s（VIP 曲应只给试听片段） =====",
//                 h5VideoDurationSec, trackDurationMs / 1000);
//         report.put("h5Baseline", kv("videoDurationSec", h5VideoDurationSec, "fullDurationSec", trackDurationMs / 1000.0));

//         // ---------------- 3. 生产入口取链（media_v2 纯 Java 取链） ----------------
//         log.info("===== 3. 调用 QishuiHander.getDownloadUrl（请求无损档 qishui_flac_2000） =====");
//         DownloadInfo downloadInfo = new DownloadInfo();
//         downloadInfo.setDownloadMusicId(trackId);
//         downloadInfo.setDownloadMusicname(trackName);
//         downloadInfo.setDownloadBrType(PlugBrType.QISHUI_FLAC_2000.getId());
//         downloadInfo.setDownloadPlugName("qishui");
//         long t0 = System.currentTimeMillis();
//         DownloadUrlResult result = hander.getDownloadUrl(downloadInfo);
//         if (result == null || result.getUrl() == null || result.getUrl().isBlank()) {
//             log.error("getDownloadUrl 未取到地址：errorMsg={}", result == null ? "null" : result.getErrorMsg());
//             report.put("error", result == null ? "null result" : result.getErrorMsg());
//             writeReport(workDir, report);
//             return;
//         }
//         HashMap<String, String> od = result.getOtherData() == null ? new HashMap<>() : result.getOtherData();
//         log.info("取链完成（{}ms）：source={} quality={} bitrate={}kbps size={}KB encrypted={} audition={} playAuth={}",
//                 System.currentTimeMillis() - t0, od.get("source"), od.get("quality"), od.get("bitrate"),
//                 od.get("size") == null ? "?" : Long.parseLong(od.get("size")) / 1024,
//                 od.get("encrypted"), od.get("audition"), od.get("playAuth"));
//         JSONObject link = kv("url", result.getUrl(), "source", od.get("source"), "quality", od.get("quality"),
//                 "bitrate", od.get("bitrate"), "size", od.get("size"), "format", od.get("format"),
//                 "encrypted", od.get("encrypted"), "audition", od.get("audition"), "kid", od.get("kid"),
//                 "playAuth", od.get("playAuth"), "hexKey", od.get("hexKey"),
//                 "plugBrTypeId", result.getPlugBrTypeId(), "requestBrTypeId", od.get("requestBrTypeId"),
//                 "effectiveBrTypeId", od.get("effectiveBrTypeId"), "videoDurationSec", od.get("itemDurationMs"));
//         report.put("downloadUrl", link);

//         String source = od.get("source");
//         boolean fullSource = "media_v2_offline".equals(source) || "app_capture".equals(source);
//         if (!fullSource || !"false".equalsIgnoreCase(od.get("audition"))) {
//             log.error("未取到 VIP 整曲音源（source={} audition={}），流程终止", source, od.get("audition"));
//             report.put("error", "not full track from media_v2/apk capture");
//             writeReport(workDir, report);
//             return;
//         }

//         // ---------------- 4. 下载密文 ----------------
//         String quality = od.getOrDefault("quality", "unknown");
//         String ext = "mp4".equalsIgnoreCase(od.get("format")) || "mp4".equalsIgnoreCase(od.get("vtype"))
//                 ? "mp4" : ("flac".equalsIgnoreCase(od.get("format")) ? "flac" : "m4a");
//         File cipherFile = new File(workDir, "cipher_" + trackId + "_" + quality + "." + ext);
//         log.info("===== 4. 下载密文 -> {} =====", cipherFile.getAbsolutePath());
//         long d0 = System.currentTimeMillis();
//         HttpRequest dlReq = HttpRequest.newBuilder(URI.create(result.getUrl()))
//                 .header("User-Agent", "Mozilla/5.0 (Linux; Android 12)")
//                 .timeout(Duration.ofMinutes(5)).GET().build();
//         HttpResponse<Path> dlResp = http.send(dlReq, HttpResponse.BodyHandlers.ofFile(cipherFile.toPath()));
//         long cipherSize = cipherFile.length();
//         log.info("下载完成：http={} 耗时={}ms 字节={}", dlResp.statusCode(), System.currentTimeMillis() - d0, cipherSize);
//         if (dlResp.statusCode() != 200 || cipherSize == 0) {
//             log.error("下载失败");
//             return;
//         }
//         report.put("cipher", kv("file", cipherFile.getAbsolutePath(), "size", cipherSize));
//         if (h5VideoDurationSec > 0 && cipherSize < 200_000L) {
//             log.warn("密文只有 {} 字节，疑似不是整曲", cipherSize);
//         }

//         // ---------------- 5. 解密 ----------------
//         log.info("===== 5. 解密（spade_a -> AES-128 密钥 -> CENC-AES-CTR） =====");
//         String playAuth = od.get("playAuth");
//         String hexKey = QishuiSpadeDecryptor.extractKey(playAuth);
//         log.info("spade_a={} kid={} -> hexKey={}", playAuth, od.get("kid"), hexKey);
//         File outBase = new File(workDir, "decoded_" + trackId + "_" + quality);
//         QishuiAudioDecryptor.DecryptResult dr = QishuiAudioDecryptor.decryptFile(
//                 cipherFile.getAbsolutePath(), playAuth, outBase.getAbsolutePath());
//         log.info("解密结果：success={} codec={} ext={} samples={} out={} err={}",
//                 dr.isSuccess(), dr.getCodec(), dr.getExtension(), dr.getSampleCount(), dr.getOutputPath(), dr.getErrorMsg());
//         if (!dr.isSuccess()) {
//             log.error("解密失败：{}", dr.getErrorMsg());
//             report.put("error", "decrypt failed: " + dr.getErrorMsg());
//             writeReport(workDir, report);
//             return;
//         }
//         File decoded = new File(dr.getOutputPath());
//         report.put("crypto", kv("algorithm", "CENC-AES-CTR (AES-128-CTR per sample, IV from senc box)",
//                 "kid", od.get("kid"), "spade_a", playAuth,
//                 "spade_a_decoded_length", java.util.Base64.getDecoder().decode(playAuth).length,
//                 "aes_key_hex", hexKey, "cipher_size", cipherSize,
//                 "decoded_file", decoded.getAbsolutePath(), "decoded_size", decoded.length(),
//                 "codec", dr.getCodec(), "sample_count", dr.getSampleCount()));

//         // ---------------- 6. ffprobe 校验整曲 ----------------
//         log.info("===== 6. ffprobe 校验 =====");
//         String ffprobe = System.getProperty("ffprobe.path", "ffprobe");
//         String probeOut = runCommand(List.of(ffprobe, "-v", "error",
//                 "-show_entries", "format=duration,bit_rate,format_name",
//                 "-show_entries", "stream=codec_name,sample_rate,channels",
//                 "-of", "default=nw=1", decoded.getAbsolutePath()), 30);
//         log.info("ffprobe 输出：\n{}", probeOut);
//         double probedDuration = parseProbeDouble(probeOut, "duration");
//         double probedBitrate = parseProbeDouble(probeOut, "bit_rate");
//         boolean fullLength = probedDuration > 0 && h5VideoDurationSec > 0
//                 && probedDuration > h5VideoDurationSec + 5.0
//                 && (trackDurationMs <= 0 || Math.abs(probedDuration - trackDurationMs / 1000.0) <= 5.0);
//         log.info("校验：解密后时长={}s（h5 试听={}s，全曲={}s）码率={}bps -> 整曲判定={}",
//                 probedDuration, h5VideoDurationSec, trackDurationMs / 1000.0, probedBitrate, fullLength);
//         report.put("ffprobe", kv("raw", probeOut, "durationSec", probedDuration, "bitrateBps", probedBitrate,
//                 "fullLength", fullLength));
//         report.put("result", kv("success", fullLength, "decodedFile", decoded.getAbsolutePath()));
//         writeReport(workDir, report);
//         log.info("===== VIP 端到端{}：{} =====", fullLength ? "通过" : "未通过", decoded.getAbsolutePath());
//     }

//     // ------------------------------------------------------------------ 工具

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

//     private static QishuiHander newQishuiHander(QishuiConfig config) {
//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);
//         ExecutorService executorService = Executors.newVirtualThreadPerTaskExecutor();
//         ReflectionTestUtils.setField(hander, "executorService", executorService);
//         return hander;
//     }

//     /**
//      * 构造「已登录」的配置缓存（模拟插件运行期数据库配置）
//      */
//     private static void prepareLoginConfigCache(String fullCookie, String sessionid, String appSessionid) {
//         Map<String, String> values = new LinkedHashMap<>();
//         for (SetConfigEnum item : SetConfigEnum.values()) {
//             if (item.getKey().startsWith("plug.qishui.")) {
//                 values.put(item.getKey(), "");
//             }
//         }
//         values.put(SetConfigEnum.PLUG_QISHUI_OPEN.getKey(), "true");
//         values.put(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_MUSIC.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_PLAYLIST.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_COOKIE.getKey(), fullCookie);
//         if (sessionid != null && !sessionid.isBlank()) {
//             values.put(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), sessionid);
//         }
//         if (appSessionid != null && !appSessionid.isBlank()) {
//             values.put(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID.getKey(), appSessionid);
//         }
//         HashMap<String, SqConfig> cache = new HashMap<>();
//         for (Map.Entry<String, String> entry : values.entrySet()) {
//             SqConfig sqConfig = new SqConfig();
//             sqConfig.setConfigKey(entry.getKey());
//             sqConfig.setConfigValue(entry.getValue());
//             cache.put(entry.getKey(), sqConfig);
//         }
//         SqConfigCache.setSqConfigMap(cache);
//     }

//     private static String readCookie() {
//         for (String path : new String[]{"qishui-session.txt", "D:/code/simple_sq_musuc_plus/qishui-session.txt"}) {
//             File f = new File(path);
//             if (!f.isFile()) {
//                 continue;
//             }
//             try {
//                 for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
//                     if (line.startsWith("cookie=")) {
//                         return line.substring("cookie=".length()).trim();
//                     }
//                 }
//             } catch (Exception e) {
//                 log.warn("读取 {} 失败：{}", path, e.getMessage());
//             }
//         }
//         return null;
//     }

//     private static String extractSessionid(String cookie) {
//         if (cookie == null) {
//             return "";
//         }
//         Matcher m = Pattern.compile("(?:^|;\\s*)sessionid=([^;]+)").matcher(cookie);
//         return m.find() ? m.group(1).trim() : "";
//     }

//     /**
//      * 从搜索结果里优先挑 VIP 专享曲（only_vip_playable=true），没有则挑第一首
//      */
//     private static JSONObject pickVipTrack(JSONObject searchJson) {
//         if (searchJson == null) {
//             return null;
//         }
//         JSONObject fallback = null;
//         JSONArray groups = searchJson.getJSONArray("result_groups");
//         for (int i = 0; groups != null && i < groups.size(); i++) {
//             JSONObject g = groups.getJSONObject(i);
//             JSONArray data = g == null ? null : g.getJSONArray("data");
//             for (int j = 0; data != null && j < data.size(); j++) {
//                 JSONObject it = data.getJSONObject(j);
//                 JSONObject entity = it == null ? null : it.getJSONObject("entity");
//                 JSONObject track = entity == null ? null : entity.getJSONObject("track");
//                 if (track == null || track.getString("id") == null || track.getJSONArray("artists") == null) {
//                     continue;
//                 }
//                 if (fallback == null) {
//                     fallback = track;
//                 }
//                 JSONObject li = track.getJSONObject("label_info");
//                 if (li != null && Boolean.TRUE.equals(li.getBoolean("only_vip_playable"))) {
//                     return track;
//                 }
//             }
//         }
//         return fallback;
//     }

//     private static JSONObject parseVideoModel(String videoModel) {
//         if (videoModel == null || videoModel.isBlank()) {
//             return null;
//         }
//         try {
//             return JSONObject.parseObject(videoModel);
//         } catch (Exception e) {
//             return null;
//         }
//     }

//     private static double parseProbeDouble(String probeOut, String key) {
//         if (probeOut == null) {
//             return 0d;
//         }
//         for (String line : probeOut.split("\\R")) {
//             if (line.startsWith(key + "=")) {
//                 try {
//                     return Double.parseDouble(line.substring(key.length() + 1).trim());
//                 } catch (NumberFormatException ignored) {
//                 }
//             }
//         }
//         return 0d;
//     }

//     private static JSONObject kv(Object... pairs) {
//         JSONObject o = new JSONObject();
//         for (int i = 0; i + 1 < pairs.length; i += 2) {
//             o.put(String.valueOf(pairs[i]), pairs[i + 1]);
//         }
//         return o;
//     }

//     private static void writeReport(File workDir, JSONObject report) {
//         try {
//             Files.writeString(new File(workDir, "vip-report.json").toPath(),
//                     report.toJSONString(JSONWriter.Feature.PrettyFormat), StandardCharsets.UTF_8);
//         } catch (Exception e) {
//             log.warn("写报告失败：{}", e.getMessage());
//         }
//     }

//     private static String runCommand(List<String> cmd, long timeoutSec) {
//         try {
//             ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
//             Process p = pb.start();
//             String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
//             if (!p.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)) {
//                 p.destroyForcibly();
//                 return out + "\n[timeout]";
//             }
//             return out;
//         } catch (Exception e) {
//             return "runCommand error: " + e.getMessage();
//         }
//     }
// }
