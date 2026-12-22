//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.alibaba.fastjson2.JSONObject;
// import com.baomidou.mybatisplus.core.MybatisConfiguration;
// import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
// import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
// import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.PlugBrType;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.base.service.SqConfigService;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.plug.entity.Album;
// import com.sqmusicplus.v3.plug.entity.Artists;
// import com.sqmusicplus.v3.plug.entity.Music;
// import com.sqmusicplus.v3.plug.entity.PlugSearchAlbumResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchArtistResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchMusicResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchResult;
// import com.sqmusicplus.v3.plug.entity.SearchKeyData;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQr;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQrEventResult;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiSession;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiVipInfo;
// import com.sqmusicplus.v3.plug.qishui.enums.QishuiQrStatus;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
// import com.sqmusicplus.v3.utils.SpringContextUtil;
// import lombok.extern.slf4j.Slf4j;
// import org.apache.ibatis.builder.MapperBuilderAssistant;
// import org.springframework.boot.context.properties.bind.BindResult;import org.springframework.boot.context.properties.bind.Bindable;
// import org.springframework.boot.context.properties.bind.Binder;
// import org.springframework.boot.env.YamlPropertySourceLoader;
// import org.springframework.context.support.GenericApplicationContext;
// import org.springframework.core.env.ConfigurableEnvironment;
// import org.springframework.core.env.PropertySource;
// import org.springframework.core.env.StandardEnvironment;
// import org.springframework.core.io.ClassPathResource;
// import org.springframework.test.util.ReflectionTestUtils;

// import java.awt.Desktop;
// import java.io.File;
// import java.lang.reflect.Field;
// import java.lang.reflect.Proxy;
// import java.net.HttpURLConnection;
// import java.net.URI;
// import java.nio.charset.StandardCharsets;
// import java.nio.file.Files;
// import java.nio.file.Path;
// import java.nio.file.Paths;
// import java.util.ArrayList;
// import java.util.Base64;
// import java.util.HashMap;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.concurrent.Executors;

// /**
//  * @Classname QishuiLoginFlowTest
//  * @Description 汽水音乐「扫码登录 → 全接口回归 → 每日签到」一体化测试脚本
//  * <p>
//  * <b>不依赖数据库</b>：用内存 map 顶替 {@code sq_config}，并把一个内存版 {@link SqConfigService}
//  * 注册进一个临时 {@code ApplicationContext}，这样 {@code updateConfigToDb} 等落库调用不会去打真实库。
//  * 唯一的外部依赖是汽水官方接口（登录、搜索、歌词、音源、会员）。
//  * </p>
//  * <p>
//  * 执行方式：直接 run 本类的 {@link #main(String[])}。
//  * <ol>
//  *     <li>读取 {@code application-qishui.yml} 并手工构造 {@link QishuiHander}（不启动 Spring）</li>
//  *     <li>调用 {@code getQrImage()} 取二维码，落盘为 {@code qishui-login-qr.png} 并自动打开</li>
//  *     <li>轮询扫码状态，等待手机确认；过期会自动换一张新码（最多换 2 次）</li>
//  *     <li>登录成功后逐项跑接口：登录态、用户信息、会员、签到、搜索、详情、歌词、专辑、歌手、
//  *         歌单、收藏、四种音质下载地址、广告位</li>
//  *     <li>输出「接口名称 / 测试场景 / 是否正常 / 问题备注」汇总表，并写入 {@code qishui-test-report.md}</li>
//  * </ol>
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/12/12
//  * @Created by SQ
//  */
// @Slf4j
// public final class QishuiLoginFlowTest {

//     /**
//      * 搜索关键词（用于验证登录后搜索是否可用）
//      */
//     private static final String SEARCH_KEYWORD = "周杰伦";

//     /**
//      * 等待扫码的总时长（毫秒）；超过后仍可继续换码，直到 {@link #MAX_QR_REFRESH}
//      */
//     private static final long LOGIN_TIMEOUT_MS = 300_000L;

//     /**
//      * 最长等待时间（毫秒）：页面开着就一直等，避免反复重启
//      */
//     private static final long MAX_WAIT_MS = 30 * 60_000L;

//     /**
//      * 扫码状态轮询间隔（毫秒）
//      * <p>passport 对 check_qrconnect 有限流，实测 1 秒一次会直接回 error_code=7，3 秒较稳。</p>
//      */
//     private static final long POLL_INTERVAL_MS = 3_000L;

//     /**
//      * 被限流后的退避间隔（毫秒）
//      */
//     private static final long RATE_LIMIT_BACKOFF_MS = 10_000L;

//     /**
//      * 限流退避上限（毫秒）
//      */
//     private static final long RATE_LIMIT_BACKOFF_MAX_MS = 60_000L;

//     /**
//      * 二维码过期后最多自动换几次
//      */
//     private static final int MAX_QR_REFRESH = 10;

//     /**
//      * 剩余有效期不足该值时主动换码；设为 0 表示不提前换，等上游报 expired 再换
//      * <p>
//      * 提前换码会缩短每张码的实际可用窗口，用户打开图后稍等一会再扫就扫到作废的码，
//      * 所以这里默认关闭：每张码用满上游给的 5 分钟。
//      * </p>
//      */
//     private static final long QR_RENEW_BEFORE_MS = 0L;

//     /**
//      * 二维码自带页面端口：浏览器打开 http://localhost:8899 即可，自动刷新
//      */
//     private static final int HTTP_PORT = 8899;

//     /**
//      * 二维码图片落地路径（当前工作目录，方便直接双击打开）
//      */
//     private static final Path QR_IMAGE_PATH = Paths.get("qishui-login-qr.png").toAbsolutePath();

//     /**
//      * 当前二维码（纯 base64，用于网页直接内联展示，避免缓存问题）
//      */
//     private static volatile String qrBase64 = "";

//     /**
//      * 登录态缓存（sessionid + Cookie），扫码成功后写入
//      * <p>下次启动存在该文件就直接复用，不用再扫一次码；删掉它即等于强制重新扫码。</p>
//      */
//     private static final Path SESSION_CACHE_PATH = Paths.get("qishui-session.txt").toAbsolutePath();

//     /**
//      * 当前二维码对应的图片版本号（每次换码 +1，页面据此刷新）
//      */
//     private static volatile int qrVersion = 0;

//     /**
//      * 当前扫码状态文案
//      */
//     private static volatile String qrStatusText = "准备中";

//     /**
//      * 当前二维码的扫码内容
//      */
//     private static volatile String qrScanUrl = "";

//     /**
//      * 当前二维码过期时间（毫秒时间戳）
//      */
//     private static volatile long qrExpireAt = 0L;

//     /**
//      * 汇总表数据：接口名称 / 测试场景 / 是否正常 / 问题备注
//      */
//     private static final List<String[]> RESULT_ROWS = new ArrayList<>();

//     /**
//      * 内存配置库（key -> SqConfig），顶替真实 sq_config 表
//      */
//     private static final Map<String, SqConfig> MEMORY_CONFIG = new LinkedHashMap<>();

//     private QishuiLoginFlowTest() {
//     }

//     public static void main(String[] args) {
//         log.info("==================== 汽水音乐扫码登录全流程测试开始 ====================");
//         startQrHttpServer();
//         QishuiHander hander = bootstrap();
//         if (hander == null) {
//             log.error("初始化失败，测试终止");
//             System.exit(1);
//             return;
//         }

//         boolean loggedIn = QishuiRequestUtil.hasLogin();
//         if (loggedIn) {
//             log.info("检测到内存中已有登录态，跳过扫码，直接跑接口测试");
//             record("getQrImage", "已有登录态（跳过扫码）", true, "内存配置中已存在 sessionid", System.currentTimeMillis());
//         } else {
//             loggedIn = waitForScanLogin(hander);
//             if (!loggedIn) {
//                 log.error("未完成扫码登录，无法验证登录态接口；仅输出已有结果");
//                 printSummary();
//                 System.exit(1);
//                 return;
//             }
//         }

//         //只检查「每日奖励 / 看广告领 VIP」时用：java ... QishuiLoginFlowTest vip
//         if (args.length > 0 && "vip".equals(args[0])) {
//             runVipCheck(hander);
//             System.exit(0);
//             return;
//         }

//         //只测指定歌曲的四档下载地址：java ... QishuiLoginFlowTest dl
//         if (args.length > 0 && "dl".equals(args[0])) {
//             runDownloadProbe(hander);
//             System.exit(0);
//             return;
//         }

//         runAllApiChecks(hander);
//         printSummary();

//         //syncCheckQrCodeStatus 用的是普通线程，不退出会挂住 JVM
//         System.exit(0);
//     }

//     // ==================================================================== 每日奖励检查（看广告领VIP）

//     /**
//      * 只检查并尝试「每日奖励」：真实打印 incentive 今日任务状态与老活动状态
//      * <p>
//      * 用于验证判定口径是否正确——手机端能领的是 incentive 当天任务（看广告拿畅听时长），
//      * {@code activity_free_vip} 是 2023 年那期早已结束的老活动。
//      * </p>
//      *
//      * @param hander 已初始化并带登录态的 handler
//      */
//     private static void runVipCheck(QishuiHander hander) {
//         log.info("==================== 汽水音乐每日奖励（看广告领VIP）状态检查 ====================");

//         QishuiVipInfo info = hander.queryVipInfo();
//         log.info("【查询结论】{}", info.getMessage());
//         log.info("【今日任务】incentive.available={} 今天可领={}秒 今天已完成={} 免费畅听到期={}",
//                 info.getIncentiveAvailable(),
//                 info.getIncentiveTodayRewardSeconds(),
//                 info.getIncentiveTodayCompleted(),
//                 info.getPlayExpireAt());
//         log.info("【老活动】activity_free_vip：{} ~ {}，活动期内已领={} 次，最近领取={}，今日状态={}（{}）",
//                 info.getFreeVipStartDate(), info.getFreeVipEndDate(), info.getAppliedCnt(),
//                 info.getLatestApplyDate(), info.getTodayStatus(), info.getTodayStatusDesc());
//         if (info.getIncentiveStages() != null && !info.getIncentiveStages().isEmpty()) {
//             log.info("【任务阶段】共 {} 档", info.getIncentiveStages().size());
//             for (Map<String, Object> stage : info.getIncentiveStages()) {
//                 log.info("  · 第{}档 reward={}秒 completed={} 日期={} ~ {}",
//                         stage.get("index"), stage.get("reward"), stage.get("completed"),
//                         stage.get("startDate"), stage.get("endDate"));
//             }
//         }

//         log.info("【提示】免费VIP/畅听奖励需在手机汽水音乐 App 看广告领取，领取后刷新查看：GET /api/plug/qishui/refreshCookie 后 GET /api/plug/qishui/vipInfo");
//     }

//     // ==================================================================== 指定歌曲下载实测（dl 模式）

//     /**
//      * 对指定歌曲逐档取下载地址，打印实际音源（档位/码率/大小/是否试听）
//      * <p>
//      * 用于回答「这类歌到底能下到什么音质、能不能拿到整曲/无损」。
//      * </p>
//      *
//      * @param hander 已初始化并带登录态的 handler
//      */
//     private static void runDownloadProbe(QishuiHander hander) {
//         String[] keywords = {"陶喆 流沙", "池昌旭 星晴"};
//         PlugBrType[] targets = {
//                 PlugBrType.QISHUI_M4A_128,
//                 PlugBrType.QISHUI_M4A_192,
//                 PlugBrType.QISHUI_M4A_320,
//                 PlugBrType.QISHUI_FLAC_2000
//         };
//         for (String keyword : keywords) {
//             log.info("==================== 下载实测：{} ====================", keyword);
//             PlugSearchResult<PlugSearchMusicResult> songResult;
//             try {
//                 songResult = hander.querySongByName(new SearchKeyData()
//                         .setSearchkey(keyword).setPlugName("qishui").setPageIndex(1).setPageSize(10));
//             } catch (Exception e) {
//                 log.error("搜索失败：{}", e.toString());
//                 continue;
//             }
//             if (songResult == null || songResult.getRecords() == null || songResult.getRecords().isEmpty()) {
//                 log.warn("搜索无结果，跳过");
//                 continue;
//             }
//             String trackId = songResult.getRecords().get(0).getId();
//             Music track;
//             try {
//                 track = hander.querySongById(trackId);
//             } catch (Exception e) {
//                 log.error("详情失败：{}", e.toString());
//                 continue;
//             }
//             if (track == null) {
//                 log.warn("歌曲详情为 null，跳过");
//                 continue;
//             }
//             log.info("命中：{} - {}，时长={}ms，trackId={}",
//                     track.getMusicName(), track.getMusicArtists(), track.getMusicDuration(), trackId);

//             for (PlugBrType brType : targets) {
//                 String tag = brType.getBit() + "bps/" + brType.getType();
//                 try {
//                     DownloadInfo downloadInfo = hander.musicToDownloadInfo(track, brType, false);
//                     if (downloadInfo == null) {
//                         log.warn("  [{}] musicToDownloadInfo 返回 null（该曲目无此档位）", tag);
//                         continue;
//                     }
//                     var result = hander.getDownloadUrl(downloadInfo);
//                     if (result == null) {
//                         log.warn("  [{}] getDownloadUrl 返回 null", tag);
//                         continue;
//                     }
//                     String url = result.getUrl();
//                     Map<String, String> extra = result.getOtherData();
//                     log.info("  [{}] 实际档位={} quality={} bitrate={}kbps size={} audition={} format={} 错误={}",
//                             tag, result.getPlugBrTypeId(),
//                             extra == null ? "" : extra.get("quality"),
//                             extra == null ? "" : extra.get("bitrate"),
//                             extra == null ? "" : extra.get("size"),
//                             extra == null ? "" : extra.get("audition"),
//                             extra == null ? "" : extra.get("format"),
//                             result.getErrorMsg() == null ? "无" : result.getErrorMsg());
//                     if (url != null && !url.isBlank()) {
//                         log.info("      url(前80)={}", url.length() > 80 ? url.substring(0, 80) + "..." : url);
//                         log.info("      直链探测：{}", probeUrl(url));
//                     } else {
//                         log.warn("      无下载地址");
//                     }
//                 } catch (Exception e) {
//                     log.error("  [{}] 异常：{}", tag, e.toString());
//                 }
//             }
//         }
//     }

//     // ==================================================================== 初始化（零数据库）

//     /**
//      * 准备配置、内存配置库、内存版 SqConfigService，并手工构造 Hander
//      *
//      * @return 可用的 Hander；失败返回 null
//      */
//     private static QishuiConfig CONF;

//     private static QishuiHander bootstrap() {
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             return null;
//         }
//         CONF = config;
//         seedMemoryConfig();
//         installInMemoryConfigService();
//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);
//         ReflectionTestUtils.setField(hander, "executorService", Executors.newVirtualThreadPerTaskExecutor());
//         log.info("已初始化（内存模式）：pcApi={}，shareHost={}", config.getPcApi(), config.getMusicShareHost());
//         //本脚本自己轮询扫码状态，必须关掉 handler 的异步监听，否则双路轮询会触发上游限流（error_code=7）
//         hander.setAutoCheckQrStatus(false);
//         log.info("已关闭 handler 自动监听，改由脚本单路轮询（避免 error_code=7 访问太频繁）");
//         loadSessionCache();
//         return hander;
//     }

//     /**
//      * 读取上次扫码成功留下的登录态（存在则直接复用，省掉重新扫码）
//      */
//     private static void loadSessionCache() {
//         try {
//             if (!Files.exists(SESSION_CACHE_PATH)) {
//                 return;
//             }
//             String text = Files.readString(SESSION_CACHE_PATH, StandardCharsets.UTF_8).trim();
//             if (text.isEmpty()) {
//                 return;
//             }
//             String sessionid = "";
//             StringBuilder cookie = new StringBuilder();
//             for (String line : text.split("\\R")) {
//                 if (line.startsWith("sessionid=")) {
//                     sessionid = line.substring("sessionid=".length()).trim();
//                 } else if (line.startsWith("cookie=") && line.length() > 7) {
//                     cookie.append(line.substring("cookie=".length()).trim());
//                 }
//             }
//             if (sessionid.isEmpty()) {
//                 return;
//             }
//             putConfig(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), sessionid);
//             putConfig(SetConfigEnum.PLUG_QISHUI_COOKIE.getKey(), cookie.toString());
//             QishuiRequestUtil.syncSessionToCookieJar(sessionid);
//             log.info("已载入本地登录态缓存：{}（sessionid={}），本次跳过扫码；想重新扫码删掉该文件即可",
//                     SESSION_CACHE_PATH, shortText(sessionid));
//         } catch (Exception e) {
//             log.warn("读取登录态缓存失败（忽略，走扫码流程）：{}", e.toString());
//         }
//     }

//     /**
//      * 扫码成功后把登录态写到本地，下次直接复用
//      */
//     private static void saveSessionCache(String sessionid, String cookie) {
//         try {
//             String content = "sessionid=" + (sessionid == null ? "" : sessionid) + System.lineSeparator()
//                     + "cookie=" + (cookie == null ? "" : cookie) + System.lineSeparator();
//             Files.writeString(SESSION_CACHE_PATH, content, StandardCharsets.UTF_8);
//             log.info("登录态已缓存到 {}，下次运行无需再扫码", SESSION_CACHE_PATH);
//         } catch (Exception e) {
//             log.warn("写入登录态缓存失败（不影响本次测试）：{}", e.toString());
//         }
//     }

//     /**
//      * 不启动 Spring，直接读 application-qishui.yml 绑定 QishuiConfig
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
//             if (!bindResult.isBound()) {
//                 log.error("未绑定到 qishui 配置，检查 application-qishui.yml 是否在 classpath");
//                 return null;
//             }
//             return bindResult.get();
//         } catch (Exception e) {
//             log.error("读取 application-qishui.yml 失败", e);
//             return null;
//         }
//     }

//     /**
//      * 造一份内存配置：插件开启、登录态为空、签到开关开启
//      */
//     private static void seedMemoryConfig() {
//         putConfig(SetConfigEnum.PLUG_QISHUI_OPEN.getKey(), "true");
//         putConfig(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), "");
//         putConfig(SetConfigEnum.PLUG_QISHUI_COOKIE.getKey(), "");
//         putConfig(SetConfigEnum.PLUG_QISHUI_QRCODE.getKey(), "");
//         putConfig(SetConfigEnum.PLUG_QISHUI_USER_INFO.getKey(), "");
//         putConfig(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN.getKey(), "false");
//         putConfig(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_MUSIC.getKey(), "false");
//         putConfig(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_PLAYLIST.getKey(), "false");
//         putConfig(SetConfigEnum.PLUG_QISHUI_TAG_SOURCE.getKey(), "auto");
//         //下载格式留空，避免 musicToDownloadInfo 把请求档位改写成别的格式
//         putConfig(SetConfigEnum.SYSTEM_DOWNLOAD_FILE_AUDIO_FORMAT.getKey(), "");
//         SqConfigCache.setSqConfigMap(new HashMap<>(MEMORY_CONFIG));
//         log.info("内存配置库已就绪，共 {} 项（未连接数据库）", MEMORY_CONFIG.size());
//     }

//     /**
//      * 装入内存版 SqConfigService：update 直接成功，select 从内存 map 取
//      * <p>
//      * 这样 {@code SqConfigCache.updateConfigToDb(...)} 不会 NPE，也不会去打真实数据库；
//      * 测试结束后进程退出，一切随风。
//      * </p>
//      */
//     private static void installInMemoryConfigService() {
//         initLambdaCache();
//         SqConfigService fakeService = (SqConfigService) Proxy.newProxyInstance(
//                 QishuiLoginFlowTest.class.getClassLoader(),
//                 new Class<?>[]{SqConfigService.class},
//                 (proxy, method, args) -> {
//                     if ("update".equals(method.getName())) {
//                         applyUpdate(args);
//                         return true;
//                     }
//                     if ("selectByKeyAndValue".equals(method.getName()) && args != null && args.length == 1) {
//                         return getOrCreate(String.valueOf(args[0]));
//                     }
//                     if ("list".equals(method.getName())) {
//                         return new ArrayList<>(MEMORY_CONFIG.values());
//                     }
//                     if ("getById".equals(method.getName())) {
//                         return null;
//                     }
//                     return defaultValue(method.getReturnType());
//                 });

//         GenericApplicationContext context = new GenericApplicationContext();
//         context.getBeanFactory().registerSingleton("sqConfigService", fakeService);
//         context.refresh();

//         try {
//             Field field = SpringContextUtil.class.getDeclaredField("applicationContext");
//             field.setAccessible(true);
//             field.set(null, context);
//             log.info("内存版 SqConfigService 已注入（applicationContext 为临时上下文）");
//         } catch (Exception e) {
//             log.error("注入临时 ApplicationContext 失败", e);
//         }
//     }

//     /**
//      * 把 {@code update(wrapper)} 的 SET 值写进内存配置库
//      * <p>
//      * 从 LambdaUpdateWrapper 的 SQL 片段里取占位符名（MPGENVALx），再到参数表里取真实值：
//      * {@code eq(config_key)} 与 {@code set(config_value)} 各占一个参数，因此分别解析。
//      * </p>
//      */
//     private static void applyUpdate(Object[] args) {
//         if (args == null || args.length == 0 || !(args[0] instanceof AbstractWrapper<?, ?, ?> wrapper)) {
//             return;
//         }
//         try {
//             Map<String, Object> params = wrapper.getParamNameValuePairs();
//             String keyParam = paramNameOf(wrapper.getSqlSegment());
//             String setSql = args[0] instanceof LambdaUpdateWrapper<?> update ? update.getSqlSet() : null;
//             String valueParam = paramNameOf(setSql);
//             if (keyParam == null || valueParam == null) {
//                 log.warn("内存配置库解析 update 语句失败，本次变更仅内存缓存生效：{} / {}", wrapper.getSqlSegment(), setSql);
//                 return;
//             }
//             Object key = params.get(keyParam);
//             Object value = params.get(valueParam);
//             if (key == null) {
//                 return;
//             }
//             putConfig(String.valueOf(key), value == null ? null : String.valueOf(value));
//         } catch (Exception e) {
//             log.warn("内存配置库写入失败：{}", e.getMessage());
//         }
//     }

//     /**
//      * 从 SQL 片段里取出 {@code #{ew.paramNameValuePairs.XXX}} 的 XXX
//      */
//     private static String paramNameOf(String sql) {
//         if (sql == null) {
//             return null;
//         }
//         String marker = "paramNameValuePairs.";
//         int start = sql.indexOf(marker);
//         if (start < 0) {
//             return null;
//         }
//         start += marker.length();
//         int end = sql.indexOf('}', start);
//         return end > start ? sql.substring(start, end) : null;
//     }

//     /**
//      * 注册 SqConfig 的实体元信息
//      * <p>
//      * {@code Wrappers.lambdaUpdate()} 需要 MyBatis-Plus 的 TableInfo 缓存，正常由 Mapper 扫描初始化；
//      * 这里不启动 Spring，就必须手工注册，否则每次写配置都会抛
//      * {@code can not find lambda cache for this entity} 并退化成只写内存。
//      * </p>
//      */
//     private static void initLambdaCache() {
//         try {
//             MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
//             assistant.setCurrentNamespace("sqmusic.qishui.test");
//             TableInfoHelper.initTableInfo(assistant, SqConfig.class);
//             log.info("已注册 SqConfig 实体元信息（Lambda 包装器可用）");
//         } catch (Exception e) {
//             log.warn("注册 SqConfig 实体元信息失败，写配置将退化为只写内存：{}", e.getMessage());
//         }
//     }

//     private static SqConfig getOrCreate(String key) {
//         return MEMORY_CONFIG.computeIfAbsent(key, k -> {
//             SqConfig config = new SqConfig();
//             config.setConfigKey(k);
//             return config;
//         });
//     }

//     private static void putConfig(String key, String value) {
//         SqConfig config = getOrCreate(key);
//         config.setConfigValue(value);
//     }

//     private static Object defaultValue(Class<?> returnType) {
//         if (returnType == null || !returnType.isPrimitive()) {
//             return null;
//         }
//         if (returnType == boolean.class) {
//             return false;
//         }
//         if (returnType == long.class) {
//             return 0L;
//         }
//         if (returnType == double.class) {
//             return 0D;
//         }
//         if (returnType == float.class) {
//             return 0F;
//         }
//         return 0;
//     }

//     // ==================================================================== 扫码登录

//     /**
//      * 取二维码 → 落盘 → 轮询等待手机确认
//      *
//      * @return 是否登录成功
//      */
//     private static boolean waitForScanLogin(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         QishuiQr qr = hander.getQrImage();
//         boolean hasQr = qr != null && qr.toDataUrl() != null;
//         record("getQrImage", "获取登录二维码", hasQr,
//                 hasQr ? "token=" + shortText(qr.getToken()) + "，扫码内容=" + qr.getScanUrl()
//                         : "返回 null，检查网络或上游接口", start);
//         if (!hasQr) {
//             return false;
//         }
//         saveQrImage(qr);

//         long deadline = System.currentTimeMillis() + LOGIN_TIMEOUT_MS;
//         //连续被限流的次数：退避时间按 10s → 20s → 40s → 60s 递增，避免一直用固定间隔撞风控窗口
//         int errorStreak = 0;
//         long hardDeadline = start + MAX_WAIT_MS;
//         QishuiQrStatus lastStatus = null;
//         int refreshed = 0;
//         int pollCount = 0;
//         while (System.currentTimeMillis() < deadline && System.currentTimeMillis() < hardDeadline) {
//             sleep(POLL_INTERVAL_MS);
//             pollCount++;
//             //剩余有效期不足 QR_RENEW_BEFORE_MS 时提前换码（默认 0 = 关闭，让每张码用满有效期）
//             if (QR_RENEW_BEFORE_MS > 0 && qrExpireAt > 0
//                     && qrExpireAt - System.currentTimeMillis() < QR_RENEW_BEFORE_MS) {
//                 if (refreshed < MAX_QR_REFRESH) {
//                     refreshed++;
//                     log.warn("二维码剩余不足 {}s，提前换第 {} 张", QR_RENEW_BEFORE_MS / 1000, refreshed);
//                     if (renewQr(hander)) {
//                         deadline = System.currentTimeMillis() + LOGIN_TIMEOUT_MS;
//                         lastStatus = null;
//                         continue;
//                     }
//                 }
//             }
//             QishuiQrEventResult event;
//             try {
//                 event = hander.checkQrCodeStatus();
//             } catch (Exception e) {
//                 log.warn("第 {} 次轮询异常：{}", pollCount, e.getMessage());
//                 continue;
//             }
//             QishuiQrStatus status = event == null ? null : event.getQrCodeLoginEvents();
//             //上游错误码（例如 error_7 访问太频繁）：按递增间隔退避后重试，不计入状态变化
//             if (event != null && event.getStatus() != null && event.getStatus().startsWith("error_")) {
//                 errorStreak++;
//                 long backoff = Math.min(RATE_LIMIT_BACKOFF_MAX_MS,
//                         RATE_LIMIT_BACKOFF_MS * (1L << Math.min(errorStreak - 1, 3)));
//                 log.warn("上游返回 {}（连续第 {} 次），退避 {}s 后再轮询",
//                         event.getStatus(), errorStreak, backoff / 1000);
//                 qrStatusText = "限流退避中";
//                 sleep(backoff);
//                 continue;
//             }
//             errorStreak = 0;
//             if (status == null) {
//                 continue;
//             }
//             qrStatusText = status.getDescribe();
//             if (status != lastStatus) {
//                 log.info("扫码状态变化：{}（原始 status={}），已等待 {}s",
//                         status.getDescribe(), event.getStatus(),
//                         (System.currentTimeMillis() - start) / 1000);
//                 lastStatus = status;
//             }

//             if (status == QishuiQrStatus.CONFIRMED) {
//                 String sessionid = event.getSessionid();
//                 if (sessionid == null || sessionid.isBlank()) {
//                     log.warn("已确认登录但未拿到 sessionid，继续轮询等下一次结果");
//                     continue;
//                 }
//                 //走真实保存逻辑（内存实现下不落库），再手工写回内存，保证后续接口能读到登录态
//                 try {
//                     hander.saveSession(sessionid, event.getRawCookie());
//                 } catch (Exception e) {
//                     log.warn("saveSession 异常（内存模式可忽略）：{}", e.getMessage());
//                 }
//                 putConfig(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), sessionid);
//                 putConfig(SetConfigEnum.PLUG_QISHUI_COOKIE.getKey(),
//                         event.getRawCookie() == null ? "" : event.getRawCookie());
//                 QishuiRequestUtil.syncSessionToCookieJar(sessionid);
//                 saveSessionCache(sessionid, event.getRawCookie());

//                 qrStatusText = "登录成功，正在跑接口…";
//                 record("checkQrCodeStatus", "扫码后轮询至登录成功", true,
//                         "sessionid=" + shortText(sessionid) + "，轮询 " + pollCount + " 次，耗时 "
//                                 + (System.currentTimeMillis() - start) / 1000 + "s", start);
//                 return true;
//             }

//             if (status == QishuiQrStatus.EXPIRED || status == QishuiQrStatus.STOP) {
//                 if (refreshed >= MAX_QR_REFRESH) {
//                     record("checkQrCodeStatus", "二维码过期后自动换码", false,
//                             "已换码 " + refreshed + " 次仍未登录", start);
//                     return false;
//                 }
//                 refreshed++;
//                 log.warn("二维码{}，自动换第 {} 张", status.getDescribe(), refreshed);
//                 if (renewQr(hander)) {
//                     deadline = System.currentTimeMillis() + LOGIN_TIMEOUT_MS;
//                     lastStatus = null;
//                 } else {
//                     record("getQrImage", "二维码过期后重新获取", false, "换码失败，返回 null", start);
//                     return false;
//                 }
//             }
//         }
//         record("checkQrCodeStatus", "等待扫码登录", false,
//                 "等待超过 " + (MAX_WAIT_MS / 60000) + " 分钟仍未确认", start);
//         return false;
//     }

//     /**
//      * 换一张新二维码：取码 → 落盘 → 同步给页面
//      *
//      * @return 是否成功
//      */
//     private static boolean renewQr(QishuiHander hander) {
//         QishuiQr newQr = hander.getQrImage();
//         if (newQr == null || newQr.toDataUrl() == null || newQr.toDataUrl().isBlank()) {
//             return false;
//         }
//         saveQrImage(newQr);
//         return true;
//     }

//     /**
//      * 二维码落盘为 PNG 并尝试用系统看图工具打开
//      */
//     private static void saveQrImage(QishuiQr qr) {
//         String dataUrl = qr.toDataUrl();
//         if (dataUrl == null || dataUrl.isBlank()) {
//             log.error("二维码内容为空，无法落盘");
//             return;
//         }
//         if (dataUrl.startsWith("http")) {
//             log.warn("上游返回的是图片地址而非 base64，请手动打开：{}", dataUrl);
//             return;
//         }
//         try {
//             int comma = dataUrl.indexOf(',');
//             String base64 = comma > 0 ? dataUrl.substring(comma + 1) : dataUrl;
//             byte[] bytes = Base64.getDecoder().decode(base64);
//             Files.write(QR_IMAGE_PATH, bytes);
//             //同步给自带页面：页面按版本号判断是否需要换图
//             qrBase64 = base64;
//             qrVersion++;
//             qrScanUrl = qr.getScanUrl() == null ? "" : qr.getScanUrl();
//             qrExpireAt = qr.getExpireTime() == null ? 0L : qr.getExpireTime() * 1000L;
//             qrStatusText = "等待扫码";
//             log.info("二维码已生成：{}（{} 字节），第 {} 版", QR_IMAGE_PATH, bytes.length, qrVersion);
//             log.info("扫码内容（App 打开的就是这个）：{}", qr.getScanUrl());
//             log.info("浏览器打开 http://localhost:{} 可持续查看最新二维码（自动换码）", HTTP_PORT);
//         } catch (Exception e) {
//             log.error("二维码落盘失败", e);
//         }
//     }

//     private static void openImage(File file) {
//         try {
//             if (!Desktop.isDesktopSupported()) {
//                 return;
//             }
//             Desktop.getDesktop().open(file);
//         } catch (Exception e) {
//             log.info("自动打开图片失败，请手动打开：{}", file.getAbsolutePath());
//         }
//     }

//     // ==================================================================== 自带二维码页面

//     /**
//      * 启动极简本地页面（{@code http://localhost:8899}）
//      * <p>
//      * 页面每 2 秒拉一次状态：二维码过期后脚本会换新码，页面自动跟着换图，不需要反复截图或重启；
//      * 扫码确认后页面显示「登录成功」，脚本继续跑后面的接口。
//      * </p>
//      */
//     private static void startQrHttpServer() {
//         try {
//             com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer
//                     .create(new java.net.InetSocketAddress("127.0.0.1", HTTP_PORT), 0);
//             server.createContext("/", exchange -> writeResponse(exchange, "text/html; charset=utf-8",
//                     pageHtml().getBytes(StandardCharsets.UTF_8)));
//             server.createContext("/status", exchange -> {
//                 long remain = qrExpireAt == 0 ? 0 : Math.max(0, (qrExpireAt - System.currentTimeMillis()) / 1000);
//                 JSONObject json = new JSONObject();
//                 json.put("version", qrVersion);
//                 json.put("status", qrStatusText);
//                 json.put("scanUrl", qrScanUrl);
//                 json.put("remain", remain);
//                 json.put("expireAt", qrExpireAt);
//                 writeResponse(exchange, "application/json; charset=utf-8",
//                         json.toJSONString().getBytes(StandardCharsets.UTF_8));
//             });
//             server.createContext("/qr.png", exchange -> {
//                 byte[] body = qrBase64.isEmpty() ? new byte[0] : Base64.getDecoder().decode(qrBase64);
//                 exchange.getResponseHeaders().add("Cache-Control", "no-store");
//                 writeResponse(exchange, "image/png", body);
//             });
//             server.setExecutor(Executors.newFixedThreadPool(2));
//             server.start();
//             log.info("二维码页面已启动：http://localhost:{}（自动刷新，无需手动换码）", HTTP_PORT);
//         } catch (Exception e) {
//             log.warn("二维码页面启动失败（不影响扫码测试）：{}", e.getMessage());
//         }
//     }

//     /**
//      * 写 HTTP 响应
//      */
//     private static void writeResponse(com.sun.net.httpserver.HttpExchange exchange, String contentType, byte[] body)
//             throws java.io.IOException {
//         exchange.getResponseHeaders().add("Content-Type", contentType);
//         //预览面板探测时会发 HEAD 请求，带 body 长度会被 sun httpserver 警告
//         if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
//             exchange.getResponseHeaders().add("Content-Length", String.valueOf(body.length));
//             exchange.sendResponseHeaders(200, -1);
//             exchange.close();
//             return;
//         }
//         exchange.sendResponseHeaders(200, body.length);
//         try (java.io.OutputStream out = exchange.getResponseBody()) {
//             out.write(body);
//         }
//     }

//     /**
//      * 二维码页面（单文件，内联样式与脚本）
//      */
//     private static String pageHtml() {
//         return """
//                 <!DOCTYPE html>
//                 <html lang="zh-CN">
//                 <head>
//                 <meta charset="utf-8">
//                 <title>汽水音乐扫码登录</title>
//                 <style>
//                   body{margin:0;padding:28px;background:#111;color:#eee;
//                        font-family:system-ui,"Microsoft YaHei",sans-serif;text-align:center}
//                   .card{max-width:560px;margin:0 auto;background:#1c1c1e;border-radius:16px;padding:24px}
//                   img{width:320px;height:320px;background:#fff;border-radius:8px}
//                   #st{font-size:22px;margin:16px 0 6px;font-weight:600}
//                   .ok{color:#4cd964}.wait{color:#ffd60a}.bad{color:#ff453a}
//                   .tip{font-size:14px;color:#aaa;margin-top:8px}
//                   .url{word-break:break-all;font-size:12px;color:#777;margin-top:14px;line-height:1.6}
//                 </style>
//                 </head>
//                 <body>
//                 <div class="card">
//                   <img id="qr" src="/qr.png" alt="二维码">
//                   <div id="st" class="wait">准备中</div>
//                   <div class="tip">手机汽水音乐 App →「我的」→ 扫一扫 → 确认登录（抖音 App 也可）</div>
//                   <div class="tip">剩余有效期：<span id="exp">-</span> 秒｜本页自动换码，无需刷新</div>
//                   <div class="url">扫码内容：<span id="url"></span></div>
//                 </div>
//                 <script>
//                 let ver = -1;
//                 function fmt(ts){
//                   if(!ts) return '-';
//                   const d = new Date(ts);
//                   const p = n => String(n).padStart(2,'0');
//                   return p(d.getHours())+':'+p(d.getMinutes())+':'+p(d.getSeconds());
//                 }
//                 async function tick(){
//                   try{
//                     const r = await fetch('/status',{cache:'no-store'});
//                     const s = await r.json();
//                     const st = document.getElementById('st');
//                     st.textContent = s.status;
//                     st.className = s.status.indexOf('成功') >= 0 ? 'ok'
//                                  : (s.status.indexOf('过期') >= 0 ? 'bad' : 'wait');
//                     document.getElementById('exp').textContent = s.remain > 0
//                         ? s.remain + ' 秒（有效至 ' + fmt(s.expireAt) + '）' : '已过期，正在换新码';
//                     document.getElementById('url').textContent = s.scanUrl || '-';
//                     if(s.version !== ver){ ver = s.version; document.getElementById('qr').src = '/qr.png?v=' + s.version; }
//                   }catch(e){}
//                 }
//                 setInterval(tick, 2000); tick();
//                 </script>
//                 </body>
//                 </html>
//                 """;
//     }

//     // ==================================================================== 全接口回归

//     /**
//      * 登录成功后的接口回归：登录态、会员、签到、搜索、详情、歌词、专辑、歌手、歌单、下载、广告
//      */
//     private static void runAllApiChecks(QishuiHander hander) {
//         //0. 搜索端点探针（登录态下逐个试，直接给出 httpCode 与返回字节数，避免继续猜）
//         probeSearchVariants();

//         //1. 登录态与用户信息
//         stepLoginApi(hander);

//         //2. 会员信息 + 每日签到
//         stepVipApi(hander);

//         //3. 搜索
//         Music track = stepSearchApi(hander);

//         //4. 详情 / 歌词 / 专辑 / 歌手（依赖搜索到的第一条结果）
//         stepDetailApi(hander, track);

//         //5. 下载地址（四种档位）
//         stepDownloadApi(hander, track);

//         //6. 我的歌单 / 收藏 / 广告位
//         stepPersonalApi(hander);
//     }

//     /**
//      * 搜索端点探针
//      * <p>
//      * 上游 pc 变体（/luna/pc/search/**）实测恒为 200 且 0 字节，非 pc 变体（/luna/search/**）
//      * 才是官方 Search 的真实入口。这里在登录态下把 4 个候选逐个打一遍并打印字节数，
//      * 出问题能直接看出是「鉴权没带上」还是「端点选错了」，不用再猜。
//      * </p>
//      */
//     private static void probeSearchVariants() {
//         if (CONF == null) {
//             return;
//         }
//         String[] paths = {
//                 CONF.getSearchTrackUrl(), "/luna/search/track", "/luna/pc/search/track",
//                 CONF.getSearchMixedUrl(), "/luna/pc/search/mixed"
//         };
//         for (String path : paths) {
//             long start = System.currentTimeMillis();
//             try {
//                 Map<String, String> query = QishuiRequestUtil.pcQuery(CONF, 0L, 20);
//                 query.put("q", "周杰伦");
//                 query.put("search_id", "");
//                 query.put("search_method", "input");
//                 query.put("debug_params", "");
//                 query.put("from_search_id", "");
//                 query.put("search_scene", "");
//                 QishuiRequestUtil.HttpResponse resp = QishuiRequestUtil.getRaw(CONF, path, query, null);
//                 int len = resp == null || resp.getBody() == null ? -1 : resp.getBody().length();
//                 log.info("搜索探针 [{}]：httpCode={}，bodyLength={}", path,
//                         resp == null ? -1 : resp.getCode(), len);
//                 if (len > 0 && len < 400) {
//                     log.info("搜索探针 [{}] body={}", path, resp.getBody());
//                 }
//             } catch (Exception e) {
//                 log.warn("搜索探针 [{}] 异常：{}", path, e.toString());
//             }
//             sleep(500);
//         }
//     }

//     private static void stepLoginApi(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         try {
//             Boolean status = hander.getLoginStatus();
//             record("getLoginStatus", "扫码登录后校验", Boolean.TRUE.equals(status),
//                     "实际=" + status, start);
//         } catch (Exception e) {
//             record("getLoginStatus", "扫码登录后校验", false, "异常：" + e.getMessage(), start);
//         }

//         start = System.currentTimeMillis();
//         try {
//             QishuiSession session = hander.getUserInfo();
//             boolean ok = session != null && session.getUserId() != null;
//             record("getUserInfo", "读取当前账号资料", ok,
//                     session == null ? "返回 null"
//                             : "昵称=" + session.getNickname() + "，uid=" + session.getUserId()
//                             + "，抖音号=" + session.getDouyinId() + "，VIP=" + session.getVip(), start);
//         } catch (Exception e) {
//             record("getUserInfo", "读取当前账号资料", false, "异常：" + e.getMessage(), start);
//         }
//     }

//     private static void stepVipApi(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         QishuiVipInfo before = null;
//         try {
//             before = hander.queryVipInfo();
//             record("queryVipInfo", "登录后查询会员/奖励状态", before != null,
//                     before == null ? "返回 null"
//                             : "正式会员=" + before.getVip()
//                             + "，今天可领=" + before.getIncentiveTodayRewardSeconds() + " 秒"
//                             + "，今天已完成=" + before.getIncentiveTodayCompleted()
//                             + "，免广告老活动状态=" + before.getTodayStatusDesc()
//                             + "，结论=" + before.getMessage(), start);
//         } catch (Exception e) {
//             record("queryVipInfo", "登录后查询会员/免费VIP", false, "异常：" + e.getMessage(), start);
//         }

//         //复核：再查一次，确认今日状态（免费VIP需在手机 App 看广告领取后刷新）
//         start = System.currentTimeMillis();
//         try {
//             QishuiVipInfo after = hander.queryVipInfo();
//             Integer rewardSec = after == null ? null : after.getIncentiveTodayRewardSeconds();
//             boolean done = after != null && Boolean.TRUE.equals(after.getTodayClaimed());
//             boolean needAd = after != null && rewardSec != null && rewardSec > 0
//                     && !Boolean.TRUE.equals(after.getIncentiveTodayCompleted());
//             boolean ok = done || needAd;
//             String note;
//             if (after == null) {
//                 note = "返回 null";
//             } else if (done) {
//                 note = "今天的奖励已领取，畅听到期=" + after.getPlayExpireAt();
//             } else if (needAd) {
//                 note = "今天可领 " + rewardSec + " 秒，状态一致（等待 App 内看广告）";
//             } else {
//                 note = "无可领任务：" + after.getMessage();
//             }
//             record("queryVipInfo", "奖励状态复核", ok, note, start);
//         } catch (Exception e) {
//             record("queryVipInfo", "奖励状态复核", false, "异常：" + e.getMessage(), start);
//         }

//         //非法 transaction_id 应优雅失败，不能抛异常
//         start = System.currentTimeMillis();
//         try {
//             QishuiVipInfo reward = hander.claimAdReward("QISHUI-TEST-INVALID-TXN");
//             record("claimAdReward", "非法 transaction_id（预期被拒）", reward != null,
//                     reward == null ? "返回 null"
//                             : "说明=" + reward.getMessage() + "（看广告奖励必须用广告 SDK 真实回调值）", start);
//         } catch (Exception e) {
//             record("claimAdReward", "非法 transaction_id（预期被拒）", false,
//                     "抛出异常（应优雅返回）：" + e.getMessage(), start);
//         }
//     }

//     /**
//      * 搜索并返回第一条结果（后续详情/下载用例依赖它）
//      */
//     private static Music stepSearchApi(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         try {
//             List<String> tips = hander.searchTip(SEARCH_KEYWORD);
//             record("searchTip", "关键词=" + SEARCH_KEYWORD, tips != null,
//                     "返回 " + (tips == null ? "null" : tips.size()) + " 条提示", start);
//         } catch (Exception e) {
//             record("searchTip", "关键词=" + SEARCH_KEYWORD, false, "异常：" + e.getMessage(), start);
//         }

//         start = System.currentTimeMillis();
//         PlugSearchResult<PlugSearchMusicResult> songResult = null;
//         try {
//             songResult = hander.querySongByName(searchKeyData());
//             boolean ok = songResult != null && songResult.getRecords() != null && !songResult.getRecords().isEmpty();
//             record("querySongByName", "关键词=" + SEARCH_KEYWORD, ok,
//                     songResult == null ? "返回 null"
//                             : "命中 " + songResult.getSearchTotal() + " 首，本页 "
//                             + (songResult.getRecords() == null ? 0 : songResult.getRecords().size()) + " 首", start);
//         } catch (Exception e) {
//             record("querySongByName", "关键词=" + SEARCH_KEYWORD, false, "异常：" + e.getMessage(), start);
//         }

//         start = System.currentTimeMillis();
//         Music track = null;
//         if (songResult != null && songResult.getRecords() != null && !songResult.getRecords().isEmpty()) {
//             String trackId = songResult.getRecords().get(0).getId();
//             try {
//                 track = hander.querySongById(trackId);
//                 record("querySongById", "trackId=" + trackId, track != null,
//                         track == null ? "返回 null" : describe(track), start);
//             } catch (Exception e) {
//                 record("querySongById", "trackId=" + trackId, false, "异常：" + e.getMessage(), start);
//             }
//         } else {
//             record("querySongById", "依赖搜索结果", false, "搜索无结果，跳过", start);
//         }
//         return track;
//     }

//     private static void stepDetailApi(QishuiHander hander, Music track) {
//         if (track == null) {
//             record("queryLyric", "依赖歌曲详情", false, "歌曲详情为 null，跳过", System.currentTimeMillis());
//             record("queryAlbumById", "依赖歌曲详情", false, "歌曲详情为 null，跳过", System.currentTimeMillis());
//             record("queryArtistById", "依赖歌曲详情", false, "歌曲详情为 null，跳过", System.currentTimeMillis());
//             return;
//         }

//         //歌词
//         long start = System.currentTimeMillis();
//         try {
//             String lyric = hander.queryLyric(track.getId());
//             boolean ok = lyric != null && !lyric.isBlank();
//             record("queryLyric", "trackId=" + track.getId(), ok,
//                     ok ? "歌词长度 " + lyric.length() + " 字符" : "返回空歌词", start);
//         } catch (Exception e) {
//             record("queryLyric", "trackId=" + track.getId(), false, "异常：" + e.getMessage(), start);
//         }

//         //专辑（优先用歌曲自带 albumId，没有则按专辑名搜索）
//         String albumId = track.getAlbumId();
//         start = System.currentTimeMillis();
//         try {
//             if (albumId == null || albumId.isBlank()) {
//                 PlugSearchResult<PlugSearchAlbumResult> albumResult = hander.queryAlbumByName(
//                         searchKeyData().setSearchkey(track.getMusicAlbum()));
//                 if (albumResult != null && albumResult.getRecords() != null && !albumResult.getRecords().isEmpty()) {
//                     albumId = albumResult.getRecords().get(0).getAlbumid();
//                 }
//             }
//             if (albumId == null || albumId.isBlank()) {
//                 record("queryAlbumById", "依赖 albumId", false, "未取到 albumId，跳过", start);
//             } else {
//                 Album album = hander.queryAlbumById(albumId);
//                 List<Music> albumSongs = hander.getAlbumSongByAlbumsId(albumId);
//                 record("queryAlbumById", "albumId=" + albumId,
//                         album != null && album.getAlbumName() != null,
//                         (album == null ? "返回 null" : "专辑=" + album.getAlbumName() + "，歌手=" + album.getAlbumArtist())
//                                 + "，专辑曲目 " + (albumSongs == null ? "null" : albumSongs.size()) + " 首", start);
//             }
//         } catch (Exception e) {
//             record("queryAlbumById", "albumId=" + albumId, false, "异常：" + e.getMessage(), start);
//         }

//         //歌手
//         String artistId = track.getArtistsIds() == null || track.getArtistsIds().isEmpty()
//                 ? null : track.getArtistsIds().get(0);
//         start = System.currentTimeMillis();
//         try {
//             if (artistId == null || artistId.isBlank()) {
//                 PlugSearchResult<PlugSearchArtistResult> artistResult = hander.queryArtistByName(
//                         searchKeyData().setSearchkey(
//                                 track.getMusicArtists() == null || track.getMusicArtists().isEmpty()
//                                         ? SEARCH_KEYWORD : track.getMusicArtists().get(0)));
//                 if (artistResult != null && artistResult.getRecords() != null && !artistResult.getRecords().isEmpty()) {
//                     artistId = artistResult.getRecords().get(0).getArtistid();
//                 }
//             }
//             if (artistId == null || artistId.isBlank()) {
//                 record("queryArtistById", "依赖 artistId", false, "未取到 artistId，跳过", start);
//             } else {
//                 Artists artist = hander.queryArtistById(artistId);
//                 List<Album> albums = hander.getAlbumsByArtist(artistId);
//                 record("queryArtistById", "artistId=" + artistId,
//                         artist != null && artist.getMusicArtistsName() != null,
//                         (artist == null ? "返回 null" : "歌手=" + artist.getMusicArtistsName())
//                                 + "，专辑 " + (albums == null ? "null" : albums.size()) + " 张", start);
//             }
//         } catch (Exception e) {
//             record("queryArtistById", "artistId=" + artistId, false, "异常：" + e.getMessage(), start);
//         }
//     }

//     /**
//      * 四种档位各取一次下载地址，并探测直链可用性
//      */
//     private static void stepDownloadApi(QishuiHander hander, Music track) {
//         if (track == null) {
//             record("getDownloadUrl", "依赖歌曲详情", false, "歌曲详情为 null，跳过", System.currentTimeMillis());
//             return;
//         }
//         PlugBrType[] targets = {
//                 PlugBrType.QISHUI_M4A_128,
//                 PlugBrType.QISHUI_M4A_192,
//                 PlugBrType.QISHUI_M4A_320,
//                 PlugBrType.QISHUI_FLAC_2000
//         };
//         for (PlugBrType brType : targets) {
//             long start = System.currentTimeMillis();
//             String scene = brType.getBit() + "bps（" + brType.getType() + "，" + brType.getValue() + "）";
//             DownloadInfo downloadInfo;
//             try {
//                 downloadInfo = hander.musicToDownloadInfo(track, brType, false);
//             } catch (Exception e) {
//                 record("musicToDownloadInfo", scene, false, "异常：" + e.getMessage(), start);
//                 continue;
//             }
//             if (downloadInfo == null) {
//                 record("getDownloadUrl", scene, false, "musicToDownloadInfo 返回 null（该曲目无此档位）", start);
//                 continue;
//             }
//             try {
//                 var result = hander.getDownloadUrl(downloadInfo);
//                 String url = result == null ? null : result.getUrl();
//                 boolean hasUrl = url != null && !url.isBlank();
//                 String probe = hasUrl ? probeUrl(url) : "";
//                 record("getDownloadUrl", scene, hasUrl,
//                         result == null ? "返回 null"
//                                 : "实际档位=" + result.getPlugBrTypeId()
//                                 + "，错误=" + (result.getErrorMsg() == null ? "无" : result.getErrorMsg())
//                                 + (hasUrl ? "，直链探测=" + probe : ""), start);
//             } catch (Exception e) {
//                 record("getDownloadUrl", scene, false, "异常：" + e.getMessage(), start);
//             }
//         }
//     }

//     private static void stepPersonalApi(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         try {
//             List<JSONObject> playlists = hander.getUserPlaylists();
//             record("getUserPlaylists", "读取我的歌单", playlists != null,
//                     "返回 " + (playlists == null ? "null" : playlists.size()) + " 个歌单", start);
//         } catch (Exception e) {
//             record("getUserPlaylists", "读取我的歌单", false, "异常：" + e.getMessage(), start);
//         }

//         start = System.currentTimeMillis();
//         try {
//             List<JSONObject> collection = hander.getMyCollectionMixed();
//             record("getMyCollectionMixed", "读取我的收藏", collection != null,
//                     "返回 " + (collection == null ? "null" : collection.size()) + " 条", start);
//         } catch (Exception e) {
//             record("getMyCollectionMixed", "读取我的收藏", false, "异常：" + e.getMessage(), start);
//         }

//         start = System.currentTimeMillis();
//         try {
//             JSONObject ads = hander.getMediaAds(null);
//             record("getMediaAds", "查询激励广告位", true,
//                     ads == null ? "返回 null（PC 端通常无广告位，属正常）" : "返回键=" + ads.keySet(), start);
//         } catch (Exception e) {
//             record("getMediaAds", "查询激励广告位", false, "异常：" + e.getMessage(), start);
//         }
//     }

//     /**
//      * HEAD 探测直链：只看能否连通与 Content-Type，不下载整首
//      */
//     private static String probeUrl(String url) {
//         HttpURLConnection connection = null;
//         try {
//             connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
//             connection.setRequestMethod("HEAD");
//             connection.setConnectTimeout(6000);
//             connection.setReadTimeout(6000);
//             connection.setRequestProperty("User-Agent", "Mozilla/5.0");
//             int code = connection.getResponseCode();
//             String type = connection.getContentType();
//             long length = connection.getContentLengthLong();
//             return "HTTP " + code + "，type=" + type + "，length=" + length;
//         } catch (Exception e) {
//             return "探测失败：" + e.getClass().getSimpleName();
//         } finally {
//             if (connection != null) {
//                 connection.disconnect();
//             }
//         }
//     }

//     // ==================================================================== 结果输出

//     private static SearchKeyData searchKeyData() {
//         return new SearchKeyData()
//                 .setSearchkey(SEARCH_KEYWORD)
//                 .setPlugName("qishui")
//                 .setPageIndex(1)
//                 .setPageSize(10);
//     }

//     private static String describe(Music music) {
//         return "歌曲=" + music.getMusicName()
//                 + "，歌手=" + music.getMusicArtists()
//                 + "，专辑=" + music.getMusicAlbum()
//                 + "，时长(ms)=" + music.getMusicDuration()
//                 + "，格式=" + music.getMusicFormat()
//                 + "，bit=" + music.getBit();
//     }

//     private static String shortText(String text) {
//         if (text == null || text.isBlank()) {
//             return "空";
//         }
//         return text.length() <= 12 ? text : text.substring(0, 12) + "...";
//     }

//     private static void sleep(long millis) {
//         try {
//             Thread.sleep(millis);
//         } catch (InterruptedException e) {
//             Thread.currentThread().interrupt();
//         }
//     }

//     /**
//      * 记录一条测试结果
//      *
//      * @param api   接口名
//      * @param scene 测试场景
//      * @param ok    是否正常
//      * @param note  备注
//      * @param start 开始时间（毫秒）
//      */
//     private static void record(String api, String scene, boolean ok, String note, long start) {
//         long cost = System.currentTimeMillis() - start;
//         RESULT_ROWS.add(new String[]{api, scene, ok ? "正常" : "异常", note + "（耗时 " + cost + "ms）"});
//         if (ok) {
//             log.info("  [通过] {} / {}：{}（{}ms）", api, scene, note, cost);
//         } else {
//             log.warn("  [失败] {} / {}：{}（{}ms）", api, scene, note, cost);
//         }
//     }

//     private static void printSummary() {
//         long pass = RESULT_ROWS.stream().filter(row -> "正常".equals(row[2])).count();
//         long fail = RESULT_ROWS.size() - pass;
//         StringBuilder builder = new StringBuilder();
//         builder.append("\n| 接口名称 | 测试场景 | 是否正常 | 问题备注 |\n");
//         builder.append("| --- | --- | --- | --- |\n");
//         for (String[] row : RESULT_ROWS) {
//             builder.append("| ").append(row[0]).append(" | ").append(row[1]).append(" | ")
//                     .append(row[2]).append(" | ").append(row[3]).append(" |\n");
//         }
//         builder.append("\n合计 ").append(RESULT_ROWS.size()).append(" 项：通过 ").append(pass)
//                 .append("，失败 ").append(fail).append("\n");
//         log.info(builder.toString());

//         try {
//             Path report = Paths.get("qishui-test-report.md").toAbsolutePath();
//             Files.writeString(report, builder.toString(), StandardCharsets.UTF_8);
//             log.info("测试报告已写入：{}", report);
//         } catch (Exception e) {
//             log.warn("测试报告写入失败：{}", e.getMessage());
//         }
//     }
// }
