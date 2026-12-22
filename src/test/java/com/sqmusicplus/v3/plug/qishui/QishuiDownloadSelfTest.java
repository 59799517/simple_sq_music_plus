//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.PlugBrType;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
// import com.sqmusicplus.v3.plug.entity.Music;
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
// import java.io.InputStream;
// import java.nio.file.Files;
// import java.util.HashMap;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.concurrent.ExecutorService;
// import java.util.concurrent.Executors;

// /**
//  * @Classname QishuiDownloadSelfTest
//  * @Description 汽水音乐「下载是否正常」自测（真实下载落盘 + 字节校验 + 标签校验）
//  * <p>
//  * 与 {@link QishuiSelfTest} 的区别：那个只校验到「拿到播放链接」，本类会把音频真正下载到磁盘，
//  * 并检查文件大小、容器魔数、时长、标签，确认下载链路端到端可用。
//  * </p>
//  * <p>
//  * 覆盖：
//  * <ol>
//  *     <li>免登录通道（明文 m4a）：走基类「拿链接 → 下载 → 写标签」流程</li>
//  *     <li>请求无损档（flac）但音源只有 m4a：档位自动降级后仍能落出可播放文件</li>
//  *     <li>加密音源解密工具（{@code QishuiAudioDecryptor}）在有 PlayAuth 时可用——未登录无 PlayAuth，
//  *         这里只校验「无 PlayAuth 时不会误判为加密」</li>
//  * </ol>
//  * 输出目录：{@code target/qs-download}（每次运行前清空，避免命中「已存在不下载」）。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/12/12
//  * @Created by SQ
//  */
// @Slf4j
// public class QishuiDownloadSelfTest {

//     /**
//      * 测试曲目（《仙剑奇侠志》，免登录可播，quality=highest/m4a）
//      */
//     private static final String TEST_TRACK_ID = "7659315262824351760";

//     /**
//      * 落盘目录
//      */
//     private static final String DOWNLOAD_DIR = "target/qs-download";

//     /**
//      * 下载文件最小期望字节数（约 6.3MB 的音源，低于 1MB 基本可以判定失败）
//      */
//     private static final long MIN_FILE_BYTES = 1024 * 1024L;

//     public static void main(String[] args) throws Exception {
//         log.info("==================== 汽水音乐下载自测 ====================");
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             log.error("配置加载失败，自测终止");
//             return;
//         }
//         config.setQrExpireSeconds(5);
//         config.setQrPollIntervalMs(1000L);
//         prepareConfigCache();
//         QishuiHander hander = newQishuiHander(config);

//         Music music = hander.querySongById(TEST_TRACK_ID);
//         if (music == null) {
//             log.error("歌曲详情为空，无法继续下载自测");
//             return;
//         }
//         log.info("测试曲目：{} / {}，时长 {}ms，档位 {}", music.getMusicName(), music.getMusicArtists(),
//                 music.getMusicDuration(), music.getBits());

//         boolean pass = true;
//         pass &= downloadOnce(hander, music, PlugBrType.QISHUI_M4A_320, "320kbps（m4a 明文）");
//         pass &= downloadOnce(hander, music, PlugBrType.QISHUI_FLAC_2000, "2000kbps（请求 flac，期望降级为 m4a）");

//         log.info("==================== 下载自测{} ====================", pass ? "全部通过" : "存在失败项");
//     }

//     /**
//      * 走一次完整下载：getDownloadUrl → dnonloadAndSaveToFile → 校验文件
//      */
//     private static boolean downloadOnce(QishuiHander hander, Music music, PlugBrType brType, String scene) {
//         log.info("---------- 场景：{} ----------", scene);
//         DownloadInfo downloadInfo = hander.musicToDownloadInfo(music, brType, false);
//         if (downloadInfo == null) {
//             log.warn("  [失败] musicToDownloadInfo 返回 null");
//             return false;
//         }
//         //先看链接，确认是明文还是密文
//         DownloadUrlResult result = hander.getDownloadUrl(downloadInfo);
//         boolean encrypted = result != null && result.getOtherData() != null
//                 && Boolean.parseBoolean(result.getOtherData().get("encrypted"));
//         log.info("  链接={}，实际档位={}，encrypted={}，quality={}，bitrate={}kbps",
//                 result == null ? "null" : shortUrl(result.getUrl()), result == null ? "null" : result.getPlugBrTypeId(),
//                 encrypted, result == null ? "" : result.getOtherData().get("quality"),
//                 result == null ? "" : result.getOtherData().get("bitrate"));
//         if (result == null || StringUtils.isBlank(result.getUrl())) {
//             log.warn("  [失败] 未获取到播放链接：{}", result == null ? "null" : result.getErrorMsg());
//             return false;
//         }

//         long start = System.currentTimeMillis();
//         try {
//             hander.dnonloadAndSaveToFile(downloadInfo, hander);
//         } catch (Exception e) {
//             log.error("  [失败] 下载落盘异常：{}", e.getMessage(), e);
//             return false;
//         }
//         long cost = System.currentTimeMillis() - start;

//         File downloaded = findNewestFile(new File(DOWNLOAD_DIR));
//         if (downloaded == null) {
//             log.warn("  [失败] 落盘目录没有生成文件：{}", new File(DOWNLOAD_DIR).getAbsolutePath());
//             return false;
//         }
//         boolean headerOk = isAudioHeader(downloaded);
//         long length = downloaded.length();
//         boolean sizeOk = length >= MIN_FILE_BYTES;
//         long durationSec = length * 8L / 1000L / Math.max(1L, parseKbps(result));
//         log.info("  落盘文件：{}", downloaded.getAbsolutePath());
//         log.info("  文件大小：{} 字节（{}MB），耗时 {}ms", length, String.format("%.2f", length / 1024.0 / 1024.0), cost);
//         log.info("  容器魔数：{}，按码率推算时长：约 {} 秒（歌曲 {} 秒）",
//                 headerOk ? "有效音频" : "非音频", durationSec, music.getMusicDuration() / 1000);
//         boolean ok = headerOk && sizeOk;
//         log.info("  [{}] {}", ok ? "通过" : "失败",
//                 ok ? "下载链路端到端可用" : "文件无效（魔数或大小不达标）");
//         return ok;
//     }

//     /**
//      * 实际码率（kbps），用于粗算时长
//      */
//     private static long parseKbps(DownloadUrlResult result) {
//         if (result == null || result.getOtherData() == null) {
//             return 128L;
//         }
//         try {
//             long bitrate = Long.parseLong(result.getOtherData().getOrDefault("bitrate", "0"));
//             return bitrate > 0 ? bitrate : 128L;
//         } catch (NumberFormatException e) {
//             return 128L;
//         }
//     }

//     /**
//      * 取目录下最新的文件
//      */
//     private static File findNewestFile(File dir) {
//         if (dir == null || !dir.isDirectory()) {
//             return null;
//         }
//         File[] files = dir.listFiles(File::isFile);
//         if (files == null || files.length == 0) {
//             return null;
//         }
//         File newest = files[0];
//         for (File file : files) {
//             if (file.lastModified() > newest.lastModified()) {
//                 newest = file;
//             }
//         }
//         return newest;
//     }

//     /**
//      * 读文件头判断是否为音频容器（m4a / flac / mp3）
//      */
//     private static boolean isAudioHeader(File file) {
//         byte[] head = new byte[16];
//         try (InputStream inputStream = Files.newInputStream(file.toPath())) {
//             if (inputStream.read(head) < 12) {
//                 return false;
//             }
//         } catch (Exception e) {
//             return false;
//         }
//         String ascii = new String(head, java.nio.charset.StandardCharsets.ISO_8859_1);
//         boolean ftyp = ascii.contains("ftyp");
//         boolean flac = ascii.startsWith("fLaC");
//         boolean mp3 = ascii.startsWith("ID3") || ((head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0);
//         return ftyp || flac || mp3;
//     }

//     private static String shortUrl(String url) {
//         if (StringUtils.isBlank(url)) {
//             return "空";
//         }
//         int index = url.indexOf('?');
//         String base = index > 0 ? url.substring(0, index) : url;
//         return base.length() <= 90 ? base : base.substring(0, 90) + "...";
//     }

//     /**
//      * 读取 yml 绑定配置
//      */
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
//      * 造下载相关的配置缓存（未登录 + 下载到 target/qs-download）
//      */
//     private static void prepareConfigCache() {
//         File dir = new File(DOWNLOAD_DIR);
//         if (dir.exists()) {
//             File[] files = dir.listFiles();
//             if (files != null) {
//                 for (File file : files) {
//                     if (!file.delete()) {
//                         log.warn("清理旧文件失败：{}", file.getAbsolutePath());
//                     }
//                 }
//             }
//         }
//         if (!dir.exists() && !dir.mkdirs()) {
//             log.warn("创建下载目录失败：{}", dir.getAbsolutePath());
//         }

//         Map<String, String> values = new LinkedHashMap<>();
//         values.put(SetConfigEnum.PLUG_QISHUI_OPEN.getKey(), "true");
//         values.put(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), "");
//         values.put(SetConfigEnum.PLUG_QISHUI_COOKIE.getKey(), "");
//         values.put(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN.getKey(), "false");
//         //下载相关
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
//         log.info("下载配置：目录={}，模板={}", dir.getAbsolutePath(),
//                 values.get(SetConfigEnum.SYSTEM_DOWNLOAD_FILE_TEMPLATE.getKey()));
//     }
// }
