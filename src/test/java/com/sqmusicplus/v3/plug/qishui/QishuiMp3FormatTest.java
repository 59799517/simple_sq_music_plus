//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.alibaba.fastjson2.JSONObject;
// import com.alibaba.fastjson2.JSONWriter;
// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.PlugBrType;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
// import com.sqmusicplus.v3.plug.entity.Music;
// import com.sqmusicplus.v3.plug.entity.PlugSearchMusicResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchResult;
// import com.sqmusicplus.v3.plug.entity.SearchKeyData;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiMediaV2Client;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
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
// import java.io.InputStream;
// import java.nio.charset.StandardCharsets;
// import java.nio.file.Files;
// import java.util.ArrayList;
// import java.util.HashMap;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.concurrent.ExecutorService;
// import java.util.concurrent.Executors;
// import java.util.concurrent.TimeUnit;
// import java.util.regex.Matcher;
// import java.util.regex.Pattern;

// /**
//  * 汽水音乐 320kbps MP3 本地转码自测（纯 PC / 脱机）
//  * <p>
//  * 汽水官方 H5 / App media_v2 只下发 AAC(m4a) 与 FLAC 码流，没有 MP3 档位：
//  * 请求 {@link PlugBrType#QISHUI_MP3_320} 时，优先用无损 FLAC（无 lossless 时用最高码率 AAC）
//  * 解密后在本地用 ffmpeg libmp3lame 转出 CBR 320kbps MP3。本测试验证：
//  * <ol>
//  *     <li>VIP 曲（有 lossless）：media_v2 FLAC 源 → 转 .mp3，ffprobe 码率约 320kbps；</li>
//  *     <li>免费曲（media_v2 无 lossless）：media_v2 highest AAC 源 → 转 .mp3，ffprobe 码率约 320kbps。</li>
//  * </ol>
//  * 全部走短信登录的 App sessionid + 纯 Java media_v2，无手机依赖。
//  * </p>
//  * <pre>
//  * java -Dffmpeg.path=/d/SDK/ffmpeg/bin/ffmpeg -Dffprobe.path=/d/SDK/ffmpeg/bin/ffprobe \
//  *      -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *      com.sqmusicplus.v3.plug.qishui.QishuiMp3FormatTest [VIP关键词] [免费关键词]
//  * </pre>
//  */
// @Slf4j
// public class QishuiMp3FormatTest {

//     private static final String DOWNLOAD_DIR = "target/qs-mp3";
//     private static final String WORK_DIR = "target/qs-mp3-flow";

//     public static void main(String[] args) throws Exception {
//         String vipKeyword = args.length > 0 ? args[0] : "倒带";
//         String freeKeyword = args.length > 1 ? args[1] : "晴天";

//         File workDir = new File(WORK_DIR);
//         if (!workDir.exists()) {
//             workDir.mkdirs();
//         }
//         File downloadDir = new File(DOWNLOAD_DIR);

//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             log.error("application-qishui.yml 绑定失败");
//             System.exit(1);
//             return;
//         }
//         String fullCookie = readCookie();
//         if (StringUtils.isBlank(fullCookie)) {
//             log.error("读取 qishui-session.txt 的 cookie 失败");
//             System.exit(1);
//             return;
//         }
//         String sessionid = extractSessionid(fullCookie);
//         config.setAppSessionid(System.getProperty("qishui.app.sessionid", ""));
//         String appSessionid = QishuiMediaV2Client.resolveAppSessionid(config);
//         if (StringUtils.isBlank(appSessionid)) {
//             log.error("未配置 App 端 sessionid（请通过短信登录或 -Dqishui.app.sessionid=... 传入）");
//             System.exit(1);
//             return;
//         }
//         prepareConfigCache(fullCookie, sessionid, appSessionid, downloadDir);
//         QishuiRequestUtil.syncSessionToCookieJar(sessionid);

//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);
//         ExecutorService executorService = Executors.newVirtualThreadPerTaskExecutor();
//         ReflectionTestUtils.setField(hander, "executorService", executorService);

//         JSONObject report = new JSONObject();
//         report.put("generatedAt", new java.util.Date().toString());
//         report.put("requestedBrType", PlugBrType.QISHUI_MP3_320.getId());

//         boolean vipOk = runOne(hander, vipKeyword, true, report, "vipTrack");
//         boolean freeOk = runOne(hander, freeKeyword, false, report, "freeTrack");
//         report.put("allSuccess", vipOk && freeOk);
//         Files.writeString(new File(workDir, "report.json").toPath(),
//                 report.toJSONString(JSONWriter.Feature.PrettyFormat), StandardCharsets.UTF_8);

//         log.info("==================== 320kbps MP3 转码自测{} ====================",
//                 (vipOk && freeOk) ? "全部通过" : "存在失败项");
//         log.info("VIP曲（{}）：{}", vipKeyword, vipOk ? "通过" : "失败");
//         log.info("免费曲（{}）：{}", freeKeyword, freeOk ? "通过" : "失败");
//         log.info("报告：{}", new File(workDir, "report.json").getAbsolutePath());
//         if (!(vipOk && freeOk)) {
//             System.exit(1);
//         }
//     }

//     private static boolean runOne(QishuiHander hander, String keyword, boolean vip, JSONObject report, String slot) {
//         JSONObject flow = new JSONObject();
//         flow.put("keyword", keyword);
//         flow.put("type", vip ? "vip" : "free");
//         report.put(slot, flow);
//         try {
//             clearDir(new File(DOWNLOAD_DIR));
//             log.info("==================== {} 320 MP3 开始：关键词={} ====================",
//                     vip ? "VIP 曲" : "免费曲", keyword);

//             SearchKeyData keyData = new SearchKeyData();
//             keyData.setSearchkey(keyword);
//             keyData.setPlugName("qishui");
//             keyData.setPageIndex(1);
//             keyData.setPageSize(20);
//             PlugSearchResult<PlugSearchMusicResult> searchResult = hander.querySongByName(keyData);
//             List<PlugSearchMusicResult> records = searchResult == null ? null : searchResult.getRecords();
//             if (records == null || records.isEmpty()) {
//                 fail(flow, "搜索无结果");
//                 return false;
//             }
//             PlugSearchMusicResult picked = pickTrack(records, keyword, vip);
//             if (picked == null) {
//                 fail(flow, "搜索结果中没有符合类型的曲目");
//                 return false;
//             }
//             String trackId = picked.getId();
//             log.info("搜索命中：trackId={} name={} 歌手={}", trackId, picked.getName(), picked.getArtistName());
//             flow.put("search", kv("trackId", trackId, "name", picked.getName(), "artists", picked.getArtistName()));

//             Music music = hander.querySongById(trackId);
//             if (music == null) {
//                 fail(flow, "querySongById 返回 null");
//                 return false;
//             }
//             long durationMs = music.getMusicDuration() == null ? 0L : music.getMusicDuration();

//             DownloadInfo downloadInfo = hander.musicToDownloadInfo(music, PlugBrType.QISHUI_MP3_320, false);
//             if (downloadInfo == null) {
//                 fail(flow, "musicToDownloadInfo 返回 null");
//                 return false;
//             }
//             DownloadUrlResult urlResult = hander.getDownloadUrl(downloadInfo);
//             if (urlResult == null || StringUtils.isBlank(urlResult.getUrl())) {
//                 fail(flow, "getDownloadUrl 未拿到地址：" + (urlResult == null ? "null" : urlResult.getErrorMsg()));
//                 return false;
//             }
//             HashMap<String, String> od = urlResult.getOtherData() == null ? new HashMap<>() : urlResult.getOtherData();
//             log.info("取链：source={} quality={} sourceFormat={} bitrate={}kbps encrypted={} transcode={}",
//                     od.get("source"), od.get("quality"), od.get("sourceFormat"), od.get("bitrate"),
//                     od.get("encrypted"), od.get("transcode"));
//             flow.put("downloadUrl", kv("source", od.get("source"), "quality", od.get("quality"),
//                     "sourceFormat", od.get("sourceFormat"), "bitrateKbps", od.get("bitrate"),
//                     "encrypted", od.get("encrypted"), "transcode", od.get("transcode"),
//                     "plugBrTypeId", urlResult.getPlugBrTypeId(), "format", od.get("format")));

//             hander.dnonloadAndSaveToFile(downloadInfo, hander);
//             File audio = findAudioFile(new File(DOWNLOAD_DIR));
//             if (audio == null) {
//                 fail(flow, "下载目录未找到音频文件");
//                 return false;
//             }
//             if (!audio.getName().toLowerCase().endsWith(".mp3")) {
//                 fail(flow, "落盘文件不是 .mp3：" + audio.getName());
//                 return false;
//             }

//             String ffprobe = System.getProperty("ffprobe.path", "ffprobe");
//             String probeOut = runCommand(List.of(ffprobe, "-v", "error",
//                     "-select_streams", "a:0",
//                     "-show_entries", "format=duration,bit_rate,format_name",
//                     "-show_entries", "stream=codec_name,sample_rate,channels",
//                     "-of", "default=nw=1", audio.getAbsolutePath()), 30);
//             JSONObject probe = parseProbe(probeOut);
//             String codec = probe.getString("codec_name");
//             String format = probe.getString("format_name");
//             double probedDuration = probe.getDoubleValue("duration");
//             double expectedSec = durationMs / 1000.0;
//             long bitrateBps = probe.getLongValue("bit_rate");
//             boolean durationOk = probedDuration > 0 && expectedSec > 0
//                     && Math.abs(probedDuration - expectedSec) <= 6.0;
//             boolean codecOk = "mp3".equalsIgnoreCase(codec);
//             boolean bitrateOk = bitrateBps >= 280_000L && bitrateBps <= 340_000L;
//             boolean success = durationOk && codecOk && bitrateOk && probe.getIntValue("channels") > 0;

//             log.info("落盘：{}（{} 字节）", audio.getName(), audio.length());
//             log.info("ffprobe：codec={} format={} 时长={}s（曲目 {}s）码率={}bps 采样率={} 声道={}",
//                     codec, format, probedDuration, expectedSec, bitrateBps,
//                     probe.getString("sample_rate"), probe.getIntValue("channels"));
//             log.info("校验结果：codecOk={} bitrateOk={} durationOk={} => {}",
//                     codecOk, bitrateOk, durationOk, success ? "通过" : "失败");
//             flow.put("download", kv("file", audio.getAbsolutePath(), "sizeBytes", audio.length()));
//             flow.put("verify", kv("codec", codec, "format", format, "durationSec", probedDuration,
//                     "expectedSec", expectedSec, "bitrateBps", bitrateBps, "codecOk", codecOk,
//                     "bitrateOk", bitrateOk, "durationOk", durationOk));
//             flow.put("success", success);
//             if (!success) {
//                 flow.put("error", "校验未通过");
//             }
//             return success;
//         } catch (Throwable e) {
//             log.error("{} 320 MP3 异常：{}", vip ? "VIP 曲" : "免费曲", e.getMessage(), e);
//             fail(flow, "异常：" + e);
//             return false;
//         }
//     }

//     private static PlugSearchMusicResult pickTrack(List<PlugSearchMusicResult> records, String keyword, boolean vip) {
//         PlugSearchMusicResult fallback = null;
//         for (PlugSearchMusicResult record : records) {
//             JSONObject labelInfo = record.getDataInfo() == null ? null
//                     : record.getDataInfo().getJSONObject("label_info");
//             boolean onlyVip = labelInfo != null && Boolean.TRUE.equals(labelInfo.getBoolean("only_vip_playable"));
//             if (onlyVip != vip) {
//                 continue;
//             }
//             if (fallback == null) {
//                 fallback = record;
//             }
//             String name = record.getName();
//             if (name != null && (name.equals(keyword) || name.contains(keyword))) {
//                 return record;
//             }
//         }
//         return fallback;
//     }

//     private static void fail(JSONObject flow, String message) {
//         log.error("流程失败：{}", message);
//         flow.put("success", false);
//         flow.put("error", message);
//     }

//     private static File findAudioFile(File dir) {
//         if (dir == null || !dir.isDirectory()) {
//             return null;
//         }
//         File[] files = dir.listFiles();
//         if (files == null) {
//             return null;
//         }
//         File best = null;
//         for (File file : files) {
//             if (!file.isFile()) {
//                 continue;
//             }
//             String lower = file.getName().toLowerCase();
//             if (!(lower.endsWith(".flac") || lower.endsWith(".m4a") || lower.endsWith(".mp3"))) {
//                 continue;
//             }
//             if (best == null || file.length() > best.length()) {
//                 best = file;
//             }
//         }
//         return best;
//     }

//     private static JSONObject parseProbe(String out) {
//         JSONObject probe = new JSONObject();
//         if (out == null) {
//             return probe;
//         }
//         for (String line : out.split("\\R")) {
//             int idx = line.indexOf('=');
//             if (idx <= 0) {
//                 continue;
//             }
//             String key = line.substring(0, idx).trim();
//             String value = line.substring(idx + 1).trim();
//             try {
//                 if ("duration".equals(key) || "bit_rate".equals(key)) {
//                     probe.put(key, Double.parseDouble(value));
//                 } else if ("channels".equals(key)) {
//                     probe.put(key, Integer.parseInt(value));
//                 } else {
//                     probe.put(key, value);
//                 }
//             } catch (NumberFormatException ignored) {
//                 probe.put(key, value);
//             }
//         }
//         return probe;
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

//     private static void prepareConfigCache(String fullCookie, String sessionid, String appSessionid, File dir) {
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
//         values.put(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), sessionid);
//         values.put(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID.getKey(), appSessionid);
//         values.put(SetConfigEnum.SYSTEM_DOWNLOAD_PATH.getKey(), dir.getAbsolutePath());
//         values.put(SetConfigEnum.SYSTEM_DOWNLOAD_FILE_TEMPLATE.getKey(), "${musicName} - ${artists}");
//         values.put(SetConfigEnum.SYSTEM_FILE_EXIST_NOT_DOWNLOAD.getKey(), "false");
//         values.put(SetConfigEnum.SYSTEM_DOWNLOAD_FILE_AUDIO_FORMAT.getKey(), "");
//         values.put(SetConfigEnum.SYSTEM_START_FILE_AND_FOLDER_SPECIAL_SYMBOL_REMOVE.getKey(), "false");
//         values.put(SetConfigEnum.EXPAND_ALIYUN_OPEN.getKey(), "false");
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
//             File file = new File(path);
//             if (!file.isFile()) {
//                 continue;
//             }
//             try {
//                 for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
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
//         Matcher matcher = Pattern.compile("(?:^|;\\s*)sessionid=([^;]+)").matcher(cookie);
//         return matcher.find() ? matcher.group(1).trim() : "";
//     }

//     private static void clearDir(File dir) {
//         if (!dir.exists() && !dir.mkdirs()) {
//             return;
//         }
//         File[] files = dir.listFiles();
//         if (files != null) {
//             for (File file : files) {
//                 if (file.isFile()) {
//                     file.delete();
//                 }
//             }
//         }
//     }

//     private static String runCommand(List<String> cmd, long timeoutSec) {
//         try {
//             Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
//             String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
//             if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
//                 p.destroyForcibly();
//                 return out + "\n[timeout]";
//             }
//             return out;
//         } catch (Exception e) {
//             return "runCommand error: " + e.getMessage();
//         }
//     }

//     private static JSONObject kv(Object... pairs) {
//         JSONObject o = new JSONObject();
//         for (int i = 0; i + 1 < pairs.length; i += 2) {
//             o.put(String.valueOf(pairs[i]), pairs[i + 1]);
//         }
//         return o;
//     }
// }
