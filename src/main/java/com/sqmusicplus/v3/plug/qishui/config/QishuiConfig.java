//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.config;

// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.plug.qishui.enums.QishuiDownloadMode;
// import com.sqmusicplus.v3.plug.base.config.PlugConfig;
// import lombok.Data;
// import org.springframework.boot.context.properties.ConfigurationProperties;
// import org.springframework.context.annotation.Configuration;

// /**
//  * @Classname QishuiConfig
//  * @Description 汽水音乐插件配置（基础URL与固定鉴权参数全部来自 application-qishui.yml）
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// @Data
// @Configuration
// @ConfigurationProperties(prefix = "qishui")
// public class QishuiConfig extends PlugConfig {

//     // ---------------------------- 基础URL ----------------------------
//     /**
//      * PC 主接口域名
//      */
//     private String pcApi;
//     /**
//      * 分享/H5 域名
//      */
//     private String musicShareHost;

//     // ---------------------------- 接口路径（相对 pcApi） ----------------------------
//     private String searchTrackUrl;
//     private String searchMixedUrl;
//     private String searchArtistUrl;
//     private String searchAlbumUrl;
//     private String searchPlaylistUrl;
//     private String trackDetailUrl;
//     private String h5SeoTrackUrl;
//     private String mediaPlayerUrl;
//     private String meUrl;
//     private String myPlaylistUrl;
//     private String myCollectionMixedUrl;
//     private String playlistDetailUrl;
//     /**
//      * 歌单详情（PC，GET + cursor 分页，返回 playlist / media_resources）
//      * <p>参考 musicdl soda.py 的 parseplaylist：该接口免登录可读，且支持分页取全量曲目。</p>
//      */
//     private String playlistDetailPcUrl;
//     /** 扫码登录接口（已停用，仅保留代码兼容） */
//     private String getQrCodeUrl;
//     private String checkQrConnectUrl;
//     private String scanLoginUrl;
//     // ---------------------------- 商业化接口路径（会员 / 免费VIP / 看广告奖励） ----------------------------
//     /**
//      * 会员中心聚合信息（POST，body 为 includes 数组；免登录可读）
//      */
//     private String commerceInfoUrl;
//     /**
//      * 广告奖励核销（POST，body 为 transaction_id）
//      */
//     private String validateRewardUrl;
//     /**
//      * 广告位素材查询（POST，body 为 slot_id / client_extra_params）
//      */
//     private String mediaAdsUrl;

//     // ---------------------------- 分享页路径（相对 musicShareHost） ----------------------------
//     /**
//      * 歌曲分享页（免登录解析伴奏信息与试听地址）
//      */
//     private String shareTrackUrl;
//     /**
//      * 专辑分享页（免登录解析专辑与曲目列表）
//      */
//     private String shareAlbumUrl;
//     /**
//      * 歌手分享页（免登录解析歌手信息与专辑列表）
//      */
//     private String shareArtistUrl;
//     /**
//      * 歌单分享页（免登录解析歌单与曲目列表）
//      */
//     private String sharePlaylistUrl;

//     // ---------------------------- PC 请求头 ----------------------------
//     private String userAgent;
//     private String backgroundType;
//     private String isBackgroundReq;
//     private String isLocalUser;

//     // ---------------------------- /luna/pc/** 固定 query ----------------------------
//     private String aid;
//     private String appName;
//     private String region;
//     private String geoRegion;
//     private String osRegion;
//     private String simRegion;
//     private String channel;
//     private String buildMode;
//     private String networkCarrier;
//     private String ac;
//     private String tzName;
//     private String resolution;
//     private String devicePlatform;
//     private String deviceType;
//     private String osVersion;
//     private String versionName;
//     private String versionCode;

//     // ---------------------------- 设备标识 ----------------------------
//     private String deviceId;
//     private String iid;
//     private String cdid;

//     // ---------------------------- 加密请求头 ----------------------------
//     private String xHelios;
//     private String xMedusa;

//     // ---------------------------- passport 扫码固定参数（扫码已停用，保留配置兼容） ----------------------------
//     private String passportJssdkVersion;
//     private String passportJssdkType;
//     private String passportIsFromTtaccountSdk;
//     private String passportNeedLogo;
//     private String passportNeedShortUrl;
//     private String passportIsNewLogin;
//     private String passportIsFrontier;
//     private String passportAccountSdkSource;
//     private String passportVersion;
//     private String passportUserAgent;

//     // ---------------------------- 其他 ----------------------------
//     private Integer qrExpireSeconds;
//     private Long qrPollIntervalMs;

//     // ---------------------------- 下载通道模式（数据库配置驱动） ----------------------------

//     /**
//      * 下载通道模式：auto（默认，App 优先回落 Web）/ android（App 完整曲库）/ pc（纯 Web 免手机）。
//      * <p>由数据库设置项 {@code plug.qishui.download.mode} 控制（默认 auto）。</p>
//      */
//     private String downloadMode = "auto";

//     /**
//      * 解析当前生效的下载通道模式：数据库优先，其次 yml，默认 {@link QishuiDownloadMode#AUTO}。
//      */
//     public QishuiDownloadMode downloadMode() {
//         String db = dbValue(SetConfigEnum.PLUG_QISHUI_DOWNLOAD_MODE);
//         return QishuiDownloadMode.from(db != null ? db : downloadMode);
//     }

//     // ---------------------------- App 端登录态（media_v2 纯 Java 签名直连） ----------------------------
//     /**
//      * Android App 端登录 sessionid（aid=8478）
//      * <p>
//      * 与 Web/PC 扫码登录的 sessionid 不通用：用 Web sessionid 请求 {@code /luna/media_v2}
//      * 会被网关返回 {@code 1000006 ERR_REQUEST_FORBIDDEN}。配置该值后，VIP 曲目可完全
//      * 由纯 Java 计算 {@code X-Gorgon} 直连 media_v2 拿到整曲/无损音源，无需手机。
//      * </p>
//      */
//     private String appSessionid;

//     /**
//      * 拼接完整地址
//      *
//      * @param path 相对路径（例如 /luna/pc/search/track）
//      * @return 完整 URL
//      */
//     public String fullUrl(String path) {
//         return joinUrl(pcApi, path);
//     }

//     /**
//      * 拼接分享页完整地址（musicShareHost + path）
//      *
//      * @param path 相对路径（例如 /qishui/share/album）
//      * @return 完整 URL
//      */
//     public String shareUrl(String path) {
//         return joinUrl(musicShareHost, path);
//     }

//     /**
//      * 二维码有效期（秒），配置缺失时兜底 300 秒
//      */
//     public int qrExpireSecondsOrDefault() {
//         return (qrExpireSeconds == null || qrExpireSeconds <= 0) ? 300 : qrExpireSeconds;
//     }

//     /**
//      * 二维码轮询间隔（毫秒），配置缺失时兜底 1000 毫秒
//      */
//     public long qrPollIntervalMsOrDefault() {
//         return (qrPollIntervalMs == null || qrPollIntervalMs <= 0) ? 1000L : qrPollIntervalMs;
//     }

//     /**
//      * 读取数据库配置（设置页可改）；配置行不存在或值为空时返回 null，交给 yml 兜底
//      */
//     private static String dbValue(SetConfigEnum key) {
//         try {
//             String value = SqConfigCache.getSqConfigValue(key);
//             return isNotBlank(value) ? value.trim() : null;
//         } catch (Exception e) {
//             return null;
//         }
//     }

//     /**
//      * 读取布尔型数据库配置；值非法（既非 true 也非 false）时返回 null
//      */
//     private static Boolean dbBoolean(SetConfigEnum key) {
//         String value = dbValue(key);
//         if (value == null) {
//             return null;
//         }
//         if ("true".equalsIgnoreCase(value)) {
//             return Boolean.TRUE;
//         }
//         if ("false".equalsIgnoreCase(value)) {
//             return Boolean.FALSE;
//         }
//         return null;
//     }

//     private static Integer parseIntOrNull(String value) {
//         try {
//             return Integer.valueOf(value);
//         } catch (NumberFormatException e) {
//             return null;
//         }
//     }

//     private static boolean isNotBlank(String value) {
//         return value != null && !value.isBlank();
//     }

//     /**
//      * 域名与路径拼接（兼容绝对地址与首尾斜杠）
//      */
//     private static String joinUrl(String host, String path) {
//         if (path == null || path.isEmpty()) {
//             return host;
//         }
//         if (path.startsWith("http://") || path.startsWith("https://")) {
//             return path;
//         }
//         if (host == null) {
//             return path;
//         }
//         String base = host.endsWith("/") ? host.substring(0, host.length() - 1) : host;
//         return path.startsWith("/") ? base + path : base + "/" + path;
//     }
// }
