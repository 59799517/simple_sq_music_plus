//package com.sqmusicplus.v3.plug.qishui.config;
//
//import com.sqmusicplus.v3.plug.base.config.PlugConfig;
//import lombok.Data;
//import org.springframework.boot.context.properties.ConfigurationProperties;
//import org.springframework.context.annotation.Configuration;
//
///**
// * @Classname QishuiConfig
// * @Description 汽水音乐插件配置（基础URL与固定鉴权参数全部来自 application-qishui.yml）
// * @Version 1.0.0
// * @Date 2026/9/18
// * @Created by SQ
// */
//@Data
//@Configuration
//@ConfigurationProperties(prefix = "qishui")
//public class QishuiConfig extends PlugConfig {
//
//    // ---------------------------- 基础URL ----------------------------
//    /**
//     * PC 主接口域名
//     */
//    private String pcApi;
//    /**
//     * 分享/H5 域名
//     */
//    private String musicShareHost;
//
//    // ---------------------------- 接口路径（相对 pcApi） ----------------------------
//    private String searchTrackUrl;
//    private String searchMixedUrl;
//    private String searchArtistUrl;
//    private String searchAlbumUrl;
//    private String searchPlaylistUrl;
//    private String trackDetailUrl;
//    private String h5SeoTrackUrl;
//    private String mediaPlayerUrl;
//    private String meUrl;
//    private String myPlaylistUrl;
//    private String myCollectionMixedUrl;
//    private String playlistDetailUrl;
//    private String getQrCodeUrl;
//    private String checkQrConnectUrl;
//
//    // ---------------------------- PC 请求头 ----------------------------
//    private String userAgent;
//    private String backgroundType;
//    private String isBackgroundReq;
//    private String isLocalUser;
//
//    // ---------------------------- /luna/pc/** 固定 query ----------------------------
//    private String aid;
//    private String appName;
//    private String region;
//    private String geoRegion;
//    private String osRegion;
//    private String simRegion;
//    private String channel;
//    private String buildMode;
//    private String networkCarrier;
//    private String ac;
//    private String tzName;
//    private String resolution;
//    private String devicePlatform;
//    private String deviceType;
//    private String osVersion;
//    private String versionName;
//    private String versionCode;
//
//    // ---------------------------- 设备标识 ----------------------------
//    private String deviceId;
//    private String iid;
//    private String cdid;
//
//    // ---------------------------- 加密请求头 ----------------------------
//    private String xHelios;
//    private String xMedusa;
//
//    // ---------------------------- passport 扫码固定参数 ----------------------------
//    private String passportJssdkVersion;
//    private String passportJssdkType;
//    private String passportIsFromTtaccountSdk;
//    private String passportNeedLogo;
//    private String passportNeedShortUrl;
//    private String passportIsNewLogin;
//    private String passportIsFrontier;
//
//    // ---------------------------- 其他 ----------------------------
//    private Integer qrExpireSeconds;
//    private Long qrPollIntervalMs;
//
//    /**
//     * 拼接完整地址
//     *
//     * @param path 相对路径（例如 /luna/pc/search/track）
//     * @return 完整 URL
//     */
//    public String fullUrl(String path) {
//        if (path == null || path.isEmpty()) {
//            return pcApi;
//        }
//        if (path.startsWith("http://") || path.startsWith("https://")) {
//            return path;
//        }
//        if (pcApi == null) {
//            return path;
//        }
//        String base = pcApi.endsWith("/") ? pcApi.substring(0, pcApi.length() - 1) : pcApi;
//        return path.startsWith("/") ? base + path : base + "/" + path;
//    }
//
//    /**
//     * 二维码有效期（秒），配置缺失时兜底 300 秒
//     */
//    public int qrExpireSecondsOrDefault() {
//        return (qrExpireSeconds == null || qrExpireSeconds <= 0) ? 300 : qrExpireSeconds;
//    }
//
//    /**
//     * 二维码轮询间隔（毫秒），配置缺失时兜底 1000 毫秒
//     */
//    public long qrPollIntervalMsOrDefault() {
//        return (qrPollIntervalMs == null || qrPollIntervalMs <= 0) ? 1000L : qrPollIntervalMs;
//    }
//}
