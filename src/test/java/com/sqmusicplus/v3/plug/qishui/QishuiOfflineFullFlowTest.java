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
// import java.util.stream.Collectors;

// /**
//  * 汽水音乐「搜索 → 取链 → 下载 → 解密 → 校验」纯 PC / 脱机全流程自测
//  * <p>
//  * 目的：验证整个体系（免费曲与 VIP 曲统一走纯 Java media_v2 取链；有 lossless 拿 FLAC，
//  * 无 lossless 自动降为最高 AAC/m4a），全程使用短信登录的 App sessionid，不依赖手机 / Frida / 扫码。
//  * </p>
//  * <p>
//  * 覆盖两条生产路径：
//  * <ol>
//  *     <li><b>免费曲</b>：{@code querySongByName} 搜索 → {@code querySongById} → {@code musicToDownloadInfo} →
//  *         {@code getDownloadUrl}（H5 明文）→ {@code dnonloadAndSaveToFile} → 落盘 m4a → ffprobe 校验整曲；</li>
//  *     <li><b>VIP 专享曲</b>：搜索 → 详情 → 请求无损档 → H5 只给试听片段 → 自动转
//  *         {@link QishuiMediaV2Client} 纯 Java {@code X-Gorgon} 直连 {@code media_v2} 拿整曲 video_model →
//  *         下载密文 → {@code QishuiAudioDecryptor} 解密成裸 FLAC → ffprobe 校验整曲。</li>
//  * </ol>
//  * 报告写入 {@code target/qs-offline-flow/report.json}，音频落盘 {@code target/qs-offline/}。
//  * </p>
//  * <pre>
//  * java -Dqishui.app.sessionid=... \
//  *      -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *      com.sqmusicplus.v3.plug.qishui.QishuiOfflineFullFlowTest [VIP关键词] [免费关键词]
//  * </pre>
//  */
// @Slf4j
// public class QishuiOfflineFullFlowTest {

//     private static final String DEFAULT_VIP_KEYWORD = "倒带";
//     private static final String DEFAULT_FREE_KEYWORD = "仙剑奇侠志";
//     private static final String DOWNLOAD_DIR = "target/qs-offline";
//     private static final String WORK_DIR = "target/qs-offline-flow";

//     public static void main(String[] args) throws Exception {
//         String vipKeyword = args.length > 0 ? args[0] : DEFAULT_VIP_KEYWORD;
//         String freeKeyword = args.length > 1 ? args[1] : DEFAULT_FREE_KEYWORD;
//         String modeArg = args.length > 2 ? args[2] : null; // 可选：android / pc / auto，验证指定模式

//         File workDir = new File(WORK_DIR);
//         if (!workDir.exists() && !workDir.mkdirs()) {
//             log.error("创建输出目录失败：{}", workDir.getAbsolutePath());
//             return;
//         }
//         File downloadDir = new File(DOWNLOAD_DIR);

//         JSONObject report = new JSONObject();
//         report.put("generatedAt", new java.util.Date().toString());

//         // ---------------- 0. 配置与登录态 ----------------
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             log.error("application-qishui.yml 绑定失败");
//             return;
//         }
//         if (modeArg != null) {
//             config.setDownloadMode(modeArg);
//             log.info("===== 指定下载模式：{} =====", config.downloadMode().getValue());
//         }

//         String fullCookie = readCookie();
//         if (StringUtils.isBlank(fullCookie)) {
//             log.error("读取 qishui-session.txt 的 cookie 失败");
//             return;
//         }
//         String sessionid = extractSessionid(fullCookie);
//         config.setAppSessionid(System.getProperty("qishui.app.sessionid", ""));
//         String appSessionid = QishuiMediaV2Client.resolveAppSessionid(config);
//         if (StringUtils.isBlank(appSessionid)) {
//             log.error("未配置 App 端 sessionid（请通过短信登录或 -Dqishui.app.sessionid=... 传入），VIP 脱机取链不可用");
//             return;
//         }
//         prepareConfigCache(fullCookie, sessionid, appSessionid, downloadDir);
//         QishuiRequestUtil.syncSessionToCookieJar(sessionid);

//         QishuiHander hander = newQishuiHander(config);
//         log.info("===== 0. 登录态：hasLogin={} webSessionid={} appSessionid={} =====",
//                 QishuiRequestUtil.hasLogin(), mask(sessionid), mask(appSessionid));
//         report.put("environment", kv("loginMode", "sms",
//                 "hasLogin", QishuiRequestUtil.hasLogin(),
//                 "webSessionid", mask(sessionid), "appSessionid", mask(appSessionid)));

//         // ---------------- 1. 免费曲全流程 ----------------
//         JSONObject freeResult = runFlow(hander, freeKeyword, false, downloadDir);
//         report.put("freeTrack", freeResult);

//         // ---------------- 2. VIP 曲全流程 ----------------
//         JSONObject vipResult = runFlow(hander, vipKeyword, true, downloadDir);
//         report.put("vipTrack", vipResult);

//         boolean freeOk = freeResult.getBooleanValue("success");
//         boolean vipOk = vipResult.getBooleanValue("success");
//         report.put("summary", kv("freeTrackSuccess", freeOk, "vipTrackSuccess", vipOk,
//                 "allSuccess", freeOk && vipOk, "phoneUsed", false));
//         writeReport(workDir, report);

//         log.info("==================== 脱机全流程自测{} ====================",
//                 (freeOk && vipOk) ? "全部通过" : "存在失败项");
//         log.info("免费曲（{}）：{}", freeKeyword, freeOk ? "通过" : "失败");
//         log.info("VIP 曲（{}）：{}", vipKeyword, vipOk ? "通过" : "失败");
//         log.info("报告：{}", new File(workDir, "report.json").getAbsolutePath());
//         if (!(freeOk && vipOk)) {
//             System.exit(1);
//         }
//     }

//     /**
//      * 跑一条完整链路：搜索 → 详情 → 取链 → 下载/解密落盘 → ffprobe 校验
//      */
//     private static JSONObject runFlow(QishuiHander hander, String keyword, boolean vip, File downloadDir) {
//         JSONObject flow = new JSONObject();
//         flow.put("keyword", keyword);
//         flow.put("type", vip ? "vip" : "free");
//         try {
//             clearDir(downloadDir);
//             log.info("==================== {} 全流程开始：关键词={} ====================",
//                     vip ? "VIP 曲" : "免费曲", keyword);

//             // 1. 搜索
//             log.info("----- {} [1/5] 搜索：querySongByName({}) -----", vip ? "VIP" : "免费", keyword);
//             SearchKeyData keyData = new SearchKeyData();
//             keyData.setSearchkey(keyword);
//             keyData.setPlugName("qishui");
//             keyData.setPageIndex(1);
//             keyData.setPageSize(20);
//             PlugSearchResult<PlugSearchMusicResult> searchResult = hander.querySongByName(keyData);
//             List<PlugSearchMusicResult> records = searchResult == null ? null : searchResult.getRecords();
//             if (records == null || records.isEmpty()) {
//                 return fail(flow, "搜索无结果");
//             }
//             PlugSearchMusicResult picked = pickTrack(records, keyword, vip);
//             if (picked == null) {
//                 return fail(flow, "搜索结果中没有符合类型的曲目（vip=" + vip + "）");
//             }
//             String trackId = picked.getId();
//             String trackName = picked.getName();
//             JSONObject labelInfo = picked.getDataInfo() == null ? null
//                     : picked.getDataInfo().getJSONObject("label_info");
//             log.info("搜索命中 {} 条，选中：trackId={} name={} 歌手={} 时长={}s only_vip_playable={}",
//                     records.size(), trackId, trackName, picked.getArtistName(),
//                     parseLong(picked.getDuration()) / 1000, labelInfo == null ? null
//                             : labelInfo.getBoolean("only_vip_playable"));
//             flow.put("search", kv("total", searchResult.getSearchTotal(), "returned", records.size(),
//                     "trackId", trackId, "name", trackName, "artists", picked.getArtistName(),
//                     "durationMs", parseLong(picked.getDuration()),
//                     "onlyVipPlayable", labelInfo == null ? null : labelInfo.getBoolean("only_vip_playable")));

//             // 2. 详情
//             log.info("----- {} [2/5] 歌曲详情：querySongById({}) -----", vip ? "VIP" : "免费", trackId);
//             Music music = hander.querySongById(trackId);
//             if (music == null) {
//                 return fail(flow, "querySongById 返回 null");
//             }
//             long durationMs = music.getMusicDuration() == null ? 0L : music.getMusicDuration();
//             log.info("详情：{} / {}，时长={}s，格式={}", music.getMusicName(), music.getMusicArtists(),
//                     durationMs / 1000, music.getMusicFormat());
//             flow.put("detail", kv("name", music.getMusicName(), "artists", music.getMusicArtists(),
//                     "durationMs", durationMs, "format", music.getMusicFormat()));

//             // 3. 取链：免费曲同样请求无损档（配置 App 端 sessionid 后统一走 media_v2，
//             //    上游有 lossless 则拿 FLAC，没有则自动降档为最高 AAC/m4a，不会写假 flac）
//             PlugBrType requested = PlugBrType.QISHUI_FLAC_2000;
//             DownloadInfo downloadInfo = hander.musicToDownloadInfo(music, requested, false);
//             if (downloadInfo == null) {
//                 return fail(flow, "musicToDownloadInfo 返回 null");
//             }
//             log.info("----- {} [3/5] 取链：getDownloadUrl（请求档位 {}） -----", vip ? "VIP" : "免费",
//                     requested.getBit());
//             long linkStart = System.currentTimeMillis();
//             DownloadUrlResult urlResult = hander.getDownloadUrl(downloadInfo);
//             long linkCost = System.currentTimeMillis() - linkStart;
//             if (urlResult == null || StringUtils.isBlank(urlResult.getUrl())) {
//                 return fail(flow, "getDownloadUrl 未拿到地址：" + (urlResult == null ? "null" : urlResult.getErrorMsg()));
//             }
//             HashMap<String, String> od = urlResult.getOtherData() == null ? new HashMap<>() : urlResult.getOtherData();
//             String source = od.get("source");
//             boolean encrypted = Boolean.parseBoolean(od.get("encrypted"));
//             boolean audition = "true".equalsIgnoreCase(od.get("audition"));
//             log.info("取链完成（{}ms）：source={} quality={} bitrate={}kbps size={}KB format={} encrypted={} audition={}",
//                     linkCost, source, od.get("quality"), od.get("bitrate"),
//                     od.get("size") == null ? "?" : parseLong(od.get("size")) / 1024,
//                     od.get("format"), encrypted, audition);
//             JSONObject linkInfo = kv("url", urlResult.getUrl(), "costMs", linkCost, "source", source,
//                     "quality", od.get("quality"), "bitrate", od.get("bitrate"), "size", od.get("size"),
//                     "format", od.get("format"), "encrypted", encrypted, "audition", audition,
//                     "kid", od.get("kid"), "playAuthPresent", StringUtils.isNotBlank(od.get("playAuth")),
//                     "plugBrTypeId", urlResult.getPlugBrTypeId(),
//                     "effectiveBrTypeId", od.get("effectiveBrTypeId"));
//             flow.put("downloadUrl", linkInfo);
//             if (vip) {
//                 if (!"media_v2_offline".equals(source)) {
//                     return fail(flow, "VIP 曲未走纯 Java media_v2 脱机通道，source=" + source);
//                 }
//                 if (!encrypted || audition || StringUtils.isBlank(od.get("playAuth"))) {
//                     return fail(flow, "VIP 曲未拿到完整加密音源（encrypted=" + encrypted
//                             + " audition=" + audition + "）");
//                 }
//             }

//             // 4. 下载 + 解密（生产入口）
//             log.info("----- {} [4/5] 下载并落盘：dnonloadAndSaveToFile -----", vip ? "VIP" : "免费");
//             long dlStart = System.currentTimeMillis();
//             hander.dnonloadAndSaveToFile(downloadInfo, hander);
//             long dlCost = System.currentTimeMillis() - dlStart;
//             File audio = findAudioFile(downloadDir);
//             if (audio == null) {
//                 return fail(flow, "下载目录未找到音频文件：" + downloadDir.getAbsolutePath());
//             }
//             log.info("落盘完成（{}ms）：{}（{} 字节，{}MB）", dlCost, audio.getName(), audio.length(),
//                     String.format("%.1f", audio.length() / 1024.0 / 1024.0));
//             flow.put("download", kv("costMs", dlCost, "file", audio.getAbsolutePath(),
//                     "sizeBytes", audio.length(), "headerOk", isAudioHeader(audio)));

//             // 5. 校验
//             log.info("----- {} [5/5] ffprobe 校验 -----", vip ? "VIP" : "免费");
//             String ffprobe = System.getProperty("ffprobe.path", "ffprobe");
//             String probeOut = runCommand(List.of(ffprobe, "-v", "error",
//                     "-select_streams", "a:0",
//                     "-show_entries", "format=duration,bit_rate,format_name",
//                     "-show_entries", "stream=codec_name,sample_rate,channels",
//                     "-of", "default=nw=1", audio.getAbsolutePath()), 30);
//             JSONObject probe = parseProbe(probeOut);
//             double probedDuration = probe.getDoubleValue("duration");
//             double expectedSec = durationMs / 1000.0;
//             boolean durationOk = probedDuration > 0 && expectedSec > 0
//                     && Math.abs(probedDuration - expectedSec) <= 6.0;
//             String codec = probe.getString("codec_name");
//             String format = probe.getString("format_name");
//             String lowerFileName = audio.getName().toLowerCase();
//             // 以实际落盘扩展名为准：.flac 必须是 flac、.m4a 必须是 aac、.mp3 必须是 mp3
//             boolean codecOk = (lowerFileName.endsWith(".flac") && "flac".equalsIgnoreCase(codec))
//                     || (lowerFileName.endsWith(".m4a") && ("aac".equalsIgnoreCase(codec)
//                             || (format != null && format.contains("mp4"))))
//                     || (lowerFileName.endsWith(".mp3") && "mp3".equalsIgnoreCase(codec));
//             boolean sizeOk = audio.length() > 1_000_000L;
//             boolean headerOk = isAudioHeader(audio);
//             boolean success = durationOk && codecOk && sizeOk && headerOk && probe.getIntValue("channels") > 0;
//             log.info("ffprobe：codec={} format={} 时长={}s（曲目 {}s，偏差允许 6s）码率={}bps 采样率={} 声道={}",
//                     codec, format, probedDuration, expectedSec, probe.getLongValue("bit_rate"),
//                     probe.getString("sample_rate"), probe.getIntValue("channels"));
//             log.info("校验结果：audioHeader={} codecOk={} sizeOk={} durationOk={} => {}",
//                     headerOk, codecOk, sizeOk, durationOk, success ? "通过" : "失败");
//             flow.put("verify", kv("codec", codec, "format", format, "durationSec", probedDuration,
//                     "expectedSec", expectedSec, "bitrateBps", probe.getLongValue("bit_rate"),
//                     "sampleRate", probe.getString("sample_rate"), "channels", probe.getIntValue("channels"),
//                     "durationOk", durationOk, "codecOk", codecOk, "sizeOk", sizeOk, "headerOk", headerOk));
//             flow.put("success", success);
//             if (!success) {
//                 flow.put("error", "校验未通过（durationOk=" + durationOk + " codecOk=" + codecOk
//                         + " sizeOk=" + sizeOk + " headerOk=" + headerOk + "）");
//             }
//             log.info("==================== {} 全流程{} ====================",
//                     vip ? "VIP 曲" : "免费曲", success ? "通过" : "失败");
//             return flow;
//         } catch (Throwable e) {
//             log.error("{} 全流程异常：{}", vip ? "VIP 曲" : "免费曲", e.getMessage(), e);
//             return fail(flow, "异常：" + e);
//         }
//     }

//     // ------------------------------------------------------------------ 选择与校验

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

//     private static JSONObject fail(JSONObject flow, String message) {
//         log.error("流程失败：{}", message);
//         flow.put("success", false);
//         flow.put("error", message);
//         return flow;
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

//     private static boolean isAudioHeader(File file) {
//         byte[] head = new byte[16];
//         try (InputStream in = Files.newInputStream(file.toPath())) {
//             if (in.read(head) < 12) {
//                 return false;
//             }
//         } catch (Exception e) {
//             return false;
//         }
//         String ascii = new String(head, StandardCharsets.ISO_8859_1);
//         boolean ftyp = ascii.contains("ftyp");
//         boolean flac = ascii.startsWith("fLaC");
//         boolean mp3 = ascii.startsWith("ID3") || ((head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0);
//         return ftyp || flac || mp3;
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

//     // ------------------------------------------------------------------ 环境准备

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
//      * 模拟插件运行期数据库配置缓存：已登录 Web Cookie + App sessionid + 下载目录
//      */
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
//         // 下载相关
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
//         log.info("配置缓存就绪：下载目录={}，模板={}", dir.getAbsolutePath(),
//                 values.get(SetConfigEnum.SYSTEM_DOWNLOAD_FILE_TEMPLATE.getKey()));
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
//             log.warn("创建下载目录失败：{}", dir.getAbsolutePath());
//             return;
//         }
//         File[] files = dir.listFiles();
//         if (files != null) {
//             for (File file : files) {
//                 if (file.isFile() && !file.delete()) {
//                     log.warn("清理旧文件失败：{}", file.getAbsolutePath());
//                 }
//             }
//         }
//     }

//     private static String runCommand(List<String> cmd, long timeoutSec) {
//         try {
//             ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
//             Process p = pb.start();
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

//     private static void writeReport(File workDir, JSONObject report) {
//         try {
//             Files.writeString(new File(workDir, "report.json").toPath(),
//                     report.toJSONString(JSONWriter.Feature.PrettyFormat), StandardCharsets.UTF_8);
//         } catch (Exception e) {
//             log.warn("写报告失败：{}", e.getMessage());
//         }
//     }

//     private static long parseLong(String value) {
//         if (value == null) {
//             return 0L;
//         }
//         try {
//             return Long.parseLong(value.trim());
//         } catch (NumberFormatException e) {
//             return 0L;
//         }
//     }

//     private static String mask(String value) {
//         if (value == null || value.length() <= 8) {
//             return value;
//         }
//         return value.substring(0, 4) + "****" + value.substring(value.length() - 4);
//     }

//     private static JSONObject kv(Object... pairs) {
//         JSONObject o = new JSONObject();
//         for (int i = 0; i + 1 < pairs.length; i += 2) {
//             o.put(String.valueOf(pairs[i]), pairs[i + 1]);
//         }
//         return o;
//     }
// }
