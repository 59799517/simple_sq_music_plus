package com.sqmusicplus.v3.controller;

import cn.hutool.core.codec.Base64;
import com.sqmusicplus.v3.base.entity.SqConfig;
import com.sqmusicplus.v3.base.enums.DbBooleanConvert;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.AjaxResult;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperCodeResult;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperLoginResult;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperStatus;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperToken;
import com.sqmusicplus.v3.plug.apple.hander.AppleMusicHander;
import com.sqmusicplus.v3.plug.kg.hander.KGHander;
import com.sqmusicplus.v3.plug.netease.hander.NeteaseHander;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQr;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQrEventResult;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiSession;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiAppLoginClient;
import com.sqmusicplus.v3.plug.qq.entity.QQMusicCookieInfo;
import com.sqmusicplus.v3.plug.qq.entity.QQMusicQr;
import com.sqmusicplus.v3.plug.qq.hander.QQHander;
import com.sqmusicplus.v3.plug.qqvip.QQvipHander;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * @Classname PlugController
 * @Description 插件控制
 * @Version 1.0.0
 * @Date 2025/8/1 17:21
 * @Created by SQ
 */
@Slf4j
@RestController
@RequestMapping("/api/plug")
public class PlugController {
    @Autowired
    private NeteaseHander neteaseHander;
    @Autowired
    private QQvipHander qqvipHander;
    @Autowired
    private QQHander qqHander;
    @Autowired
    private KGHander kGHander;
//     @Autowired
//     private QishuiHander qishuiHander;
    @Autowired
    private AppleMusicHander appleMusicHander;

    //plug签到与登录
    /**
     * 获取酷狗登录二维码
     * @return
     */
    @GetMapping("/kg/getQrImage")
    public AjaxResult getKgQrimage(){
        SqConfig kgopenconfigKey = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_KG_OPEN.getKey());
        if (kgopenconfigKey.getConfigValue().equals(DbBooleanConvert.YES.getBooleanValue().toString())){
            return AjaxResult.success("成功", kGHander.getQrImage());
        }
        return AjaxResult.error("酷狗插件未开启");
    }


    /**
     * 获取酷狗扫码信息
     */
    @GetMapping("/kg/checkQrCodeStatus")
    public AjaxResult  getKGcheckQrCodeStatus(){
        SqConfig kgopenconfigKey = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_KG_OPEN.getKey());
        if (kgopenconfigKey.getConfigValue().equals(DbBooleanConvert.YES.getBooleanValue().toString())){
            return AjaxResult.success("成功", kGHander.checkQrCodeStatus());
        }
        return AjaxResult.error("酷狗插件未开启");
    }
    /**
     * 微信扫酷狗登录二维码生成
     */
    @GetMapping("/kg/getWxQrImage")
    public AjaxResult  getWxQrImage(){
        SqConfig kgopenconfigKey = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_KG_OPEN.getKey());
        if (kgopenconfigKey.getConfigValue().equals(DbBooleanConvert.YES.getBooleanValue().toString())){
            return AjaxResult.success("成功", kGHander.getWxQrImage());
        }
        return AjaxResult.error("酷狗插件未开启");
    }


    /**
     * 微信扫酷狗登录二维码检测
     */
    @GetMapping("/kg/checkWxQrCodeStatus")
    public AjaxResult  checkWxQrCodeStatus(){
        SqConfig kgopenconfigKey = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_KG_OPEN.getKey());
        if (kgopenconfigKey.getConfigValue().equals(DbBooleanConvert.YES.getBooleanValue().toString())){
            return AjaxResult.success("成功", kGHander.checkWxQrCodeStatus());
        }
        return AjaxResult.error("酷狗插件未开启");
    }

    /**
     * 刷新酷狗token
     */
    @GetMapping("/kg/refreshToken")
    public AjaxResult refreshKGToken(){
        SqConfig kgopenconfigKey = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_KG_OPEN.getKey());
        if (kgopenconfigKey.getConfigValue().equals(DbBooleanConvert.YES.getBooleanValue().toString())){
            boolean b = kGHander.refreshToken();
            return  b?AjaxResult.success("成功"):AjaxResult.error("失败");
        }
        return AjaxResult.error("酷狗插件未开启");
    }

    /**
     * 酷狗签到
     * @return
     */
    @GetMapping("/kg/signIn")
    public AjaxResult  kgSignIn(){
        SqConfig kgopenconfigKey = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_KG_OPEN.getKey());
        if (kgopenconfigKey.getConfigValue().equals(DbBooleanConvert.YES.getBooleanValue().toString())){
            boolean b = kGHander.signIn();
            return  b?AjaxResult.success("成功"):AjaxResult.error("失败");
        }
        return AjaxResult.error("酷狗插件未开启");
    }

    /**
     * qqVIP登录相关（QQ二维码）
     * @return
     */
    @GetMapping("/qqvip/getQrImage")
    public AjaxResult  getQQvipQrimage(){
            QQMusicQr qqLoginQr = qqHander.getQQLoginQr();
            String image ="data:"+qqLoginQr.getMimeType()+";base64,"+ Base64.encode(qqLoginQr.getData());
            return AjaxResult.success("成功", image);
    }

    /**
     * 微信登录二维码
     * @return
     */
    @GetMapping("/qqvip/getWechatQrImage")
    public AjaxResult  getWechatQrImage(){
        QQMusicQr qqLoginQr = qqHander.getWechatLoginQr();
        String image ="data:"+qqLoginQr.getMimeType()+";base64,"+ Base64.encode(qqLoginQr.getData());
        return AjaxResult.success("成功", image);
    }

    /**
     * QQ二维码检测
     */
    @GetMapping("/qqvip/checkQrCodeStatus")
    public AjaxResult  getQQvipcheckQrCodeStatus() {
        SqConfig sqConfig = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_QQVIP_OPEN.getKey());
        if (sqConfig.getConfigValue().equals(DbBooleanConvert.YES.getBooleanValue().toString())){
            SqConfig sqConfigCookie = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_QQVIP_COOKIE.getKey());
            if (sqConfigCookie != null && StringUtils.isNotBlank(sqConfigCookie.getConfigValue())) {
                QQMusicCookieInfo qqMusicCookieInfo = qqHander.refreshToken();
                if (qqMusicCookieInfo != null) {
                    return AjaxResult.success("成功", "扫码成功");
                }else{
                    return AjaxResult.error("失败请稍等或者重新扫码");
                }
            } else {
                return AjaxResult.error("失败请稍等或者重新扫码");
            }
        }
        return AjaxResult.error("qqvip插件未开启");
    }
    /**
     * 手动刷新QQ登录cookie
     */
    @GetMapping("/qqvip/refreshQQvipCookie")
    public AjaxResult refreshQQvipCookies(){
            QQMusicCookieInfo qqMusicCookieInfo = qqHander.refreshToken();
            if (qqMusicCookieInfo != null) {
                return AjaxResult.success("成功", "刷新成功");
            }
        return AjaxResult.error("登录信息失效，请重新通过短信登录！");
    }

//     // ================================ 汽水音乐 ================================
// 
//     // 汽水音乐扫码登录已停用：无法用于下载（Web 扫码 sessionid 调 media_v2 会被拒 1000006），
//     // 登录统一走短信登录（POST /api/plug/qishui/appLogin/sendCode + /sms，或 /api/config 同款接口）。
//     //
//     // /**
//     //  * 获取汽水音乐登录二维码（返回 data:image/png;base64,xxx）
//     //  */
//     // @GetMapping("/qishui/getQrImage")
//     // public AjaxResult getQishuiQrImage() {
//     //     if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//     //         return AjaxResult.error("汽水音乐插件未开启");
//     //     }
//     //     QishuiQr qr = qishuiHander.getQrImage();
//     //     if (qr == null) {
//     //         return AjaxResult.error("汽水音乐扫码登录已停用，请使用短信登录");
//     //     }
//     //     return AjaxResult.success("成功", qr.toDataUrl());
//     // }
//     //
//     // /**
//     //  * 汽水音乐二维码检测
//     //  */
//     // @GetMapping("/qishui/checkQrCodeStatus")
//     // public AjaxResult getQishuiCheckQrCodeStatus() {
//     //     if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//     //         return AjaxResult.error("汽水音乐插件未开启");
//     //     }
//     //     QishuiQrEventResult result = qishuiHander.checkQrCodeStatus();
//     //     if (result == null || result.getQrCodeLoginEvents() == null) {
//     //         return AjaxResult.error("失败请稍等或者重新扫码");
//     //     }
//     //     return AjaxResult.success(result.getQrCodeLoginEvents().getDescribe(), result.getStatus());
//     // }
// 
//     /**
//      * 汽水音乐登录状态
//      */
//     @GetMapping("/qishui/getLoginStatus")
//     public AjaxResult getQishuiLoginStatus() {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         boolean loginStatus = Boolean.TRUE.equals(qishuiHander.getLoginStatus());
//         return loginStatus ? AjaxResult.success("成功", "登录有效") : AjaxResult.error("登录已失效，请通过短信登录");
//     }
// 
//     /**
//      * 刷新汽水音乐登录态与用户信息（Cookie / 会员信息）
//      * <p>
//      * 免费VIP与看广告畅听奖励需在手机汽水音乐 App 内看完广告领取；
//      * 领取完成后调用本接口刷新登录态/用户信息，再调用 {@code /qishui/vipInfo} 查看领取结果。</p>
//      */
//     @GetMapping("/qishui/refreshCookie")
//     public AjaxResult refreshQishuiCookie() {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         QishuiSession session = qishuiHander.getUserInfo();
//         if (session == null) {
//             return AjaxResult.error("登录信息失效，请重新通过短信登录！");
//         }
//         return AjaxResult.success("成功", session);
//     }
// 
//     /**
//      * 汽水音乐会员状态（正式会员 / 免费VIP日历 / 看广告畅听时长）
//      * <p>
//      * 免登录也能返回活动配置与日历；未登录时读不到「当前账号」的领取进度。
//      * 免费VIP/看广告奖励无法由定时任务自动领取：请先在手机汽水音乐 App 内看广告领取，
//      * 再调用 {@code /qishui/refreshCookie}（或本接口重新查询）查看最新状态。
//      * </p>
//      */
//     @GetMapping("/qishui/vipInfo")
//     public AjaxResult getQishuiVipInfo() {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         return AjaxResult.success("成功", qishuiHander.queryVipInfo());
//     }
// 
//     /**
//      * 手动领取当天免费VIP
//      * <p>
//      * 已移除：免费VIP奖励必须先完整看完激励视频广告（transaction_id 由广告 SDK 下发且上游核验曝光），
//      * 服务端无法自动完成；请在手机汽水音乐 App 看广告领取后调用 {@code /qishui/refreshCookie}
//      * 或 {@code /qishui/vipInfo} 刷新查看。
//      * </p>
//      */
//     /*
//     @PostMapping("/qishui/applyFreeVip")
//     public AjaxResult applyQishuiFreeVip() {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         return AjaxResult.success("成功", qishuiHander.applyFreeVip());
//     }
//     */
// 
//     /**
//      * 核销看广告奖励
//      * <p>
//      * 只接受广告 SDK 真实回调下发的 {@code transaction_id}（服务端会向广告平台核对曝光），
//      * 插件不构造、不伪造该值，因此常规使用中这个接口基本用不到。
//      * </p>
//      *
//      * @param body 请求体：{@code {"transaction_id":"..."}}
//      */
//     @PostMapping("/qishui/claimAdReward")
//     public AjaxResult claimQishuiAdReward(@RequestBody(required = false) HashMap<String, Object> body) {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         return AjaxResult.success("成功", qishuiHander.claimAdReward(text(body, "transaction_id")));
//     }
// 
//     /**
//      * 查询广告位素材（仅用于确认当前账号/设备是否有激励视频广告位，PC 端通常为空）
//      *
//      * @param slotId 广告位 id，可空
//      */
//     @GetMapping("/qishui/mediaAds")
//     public AjaxResult getQishuiMediaAds(@org.springframework.web.bind.annotation.RequestParam(required = false) String slotId) {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         Object ads = qishuiHander.getMediaAds(slotId);
//         return ads == null ? AjaxResult.error("查询广告位失败（未登录或上游拒绝）") : AjaxResult.success("成功", ads);
//     }
// 
//     /**
//      * 汽水音乐 App 端登录态（脱机 media_v2 用的 App sessionid 是否就绪）
//      */
//     @GetMapping("/qishui/appLogin/status")
//     public AjaxResult getQishuiAppLoginStatus() {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         return AjaxResult.success("成功", qishuiHander.getAppLoginStatus());
//     }
// 
//     /**
//      * 发送汽水音乐 App 端登录短信验证码（纯请求，不依赖手机/Frida）
//      *
//      * @param body 请求体：{@code {"mobile":"138xxxxxxxx"}}
//      */
//     @PostMapping("/qishui/appLogin/sendCode")
//     public AjaxResult sendQishuiAppSmsCode(@RequestBody(required = false) HashMap<String, Object> body) {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         QishuiAppLoginClient.LoginResult result = qishuiHander.sendAppSmsCode(text(body, "mobile"));
//         if (result == null || !result.isSuccess()) {
//             return AjaxResult.error(appLoginError(result, "发送验证码失败"));
//         }
//         return AjaxResult.success("验证码已发送", result);
//     }
// 
//     /**
//      * 汽水音乐 App 端短信验证码登录（成功后 App sessionid 自动落库，搜索/media_v2 统一可用）
//      *
//      * @param body 请求体：{@code {"mobile":"138xxxxxxxx","code":"123456"}}
//      */
//     @PostMapping("/qishui/appLogin/sms")
//     public AjaxResult qishuiAppSmsLogin(@RequestBody(required = false) HashMap<String, Object> body) {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         QishuiAppLoginClient.LoginResult result = qishuiHander.appSmsLogin(text(body, "mobile"), text(body, "code"));
//         if (result == null || !result.isSuccess()) {
//             return AjaxResult.error(appLoginError(result, "App 端短信登录失败"));
//         }
//         return AjaxResult.success("App 端登录成功", result);
//     }
// 
//     /**
//      * 查询汽水音乐下载通道模式（auto / android / pc）与两套通道就绪状态。
//      */
//     @GetMapping("/qishui/downloadMode")
//     public AjaxResult getQishuiDownloadMode() {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         return AjaxResult.success("成功", qishuiHander.getDownloadModeStatus());
//     }
// 
//     /**
//      * 切换汽水音乐下载通道模式。
//      * <p>请求体：{@code {"mode":"android"}}（可选值 auto / android / pc，兼容 app / web 别名）。</p>
//      * <ul>
//      *     <li>android —— App media_v2 + X-Gorgon，可下 VIP 整曲 / 无损（需短信登录的 App sessionid）</li>
//      *     <li>pc —— 纯 Web/H5 + Cookie，免手机，免费曲整曲 / VIP 试听</li>
//      *     <li>auto —— App 优先，失败回落 Web（默认）</li>
//      * </ul>
//      */
//     @PostMapping("/qishui/downloadMode")
//     public AjaxResult setQishuiDownloadMode(@RequestBody(required = false) HashMap<String, Object> body) {
//         if (!isPlugOpen(SetConfigEnum.PLUG_QISHUI_OPEN)) {
//             return AjaxResult.error("汽水音乐插件未开启");
//         }
//         return AjaxResult.success("下载通道模式已切换", qishuiHander.setDownloadMode(text(body, "mode")));
//     }
// 
//     /**
//      * 把登录失败结果转成可读提示（含上游 error_code/description 与限流 retry_time）
//      */
//     private static String appLoginError(QishuiAppLoginClient.LoginResult result, String prefix) {
//         if (result == null) {
//             return prefix;
//         }
//         StringBuilder sb = new StringBuilder(prefix);
//         if (result.getErrorCode() != 0) {
//             sb.append("（error_code=").append(result.getErrorCode()).append("）");
//         }
//         if (result.getDescription() != null && !result.getDescription().isEmpty()) {
//             sb.append("：").append(result.getDescription());
//         }
//         if (result.getRetryTime() > 0) {
//             sb.append("，请 ").append(result.getRetryTime()).append(" 秒后重试");
//         }
//         if (result.getErrorCode() == 7 || result.getDescription() != null
//                 && (result.getDescription().contains("频繁") || result.getDescription().contains("风控"))) {
//             sb.append("（触发上游风控限流，建议等待几分钟后换网络/设备重试）");
//         }
//         return sb.toString();
//     }
// 
    // ================================ apple 音乐（wrapper-lite + 共享数据卷） ================================

    /**
     * Apple 登录态（是否已登录、是否在等 2FA 验证码）
     */
    @GetMapping("/apple/getLoginStatus")
    public AjaxResult getAppleLoginStatus() {
        AppleWrapperStatus status = appleMusicHander.getLoginStatus();
        return status.isOk() ? AjaxResult.success("成功", status) : AjaxResult.error(status.getError(), status);
    }

    /**
     * Apple wrapper 服务状态（登录态、容器内登录脚本状态、wrapper-lite 接口探活、数据卷目录）
     */
    @GetMapping("/apple/status")
    public AjaxResult getAppleWrapperStatus() {
        AppleWrapperStatus status = appleMusicHander.getWrapperStatus();
        return status.isOk() ? AjaxResult.success("成功", status) : AjaxResult.error(status.getError(), status);
    }

    /**
     * Apple 登录
     * <p>参数全部从请求体（JSON）取：{@code {"username":"...","password":"...","force":false}}。
     * 账号密码<b>可以完全不传</b>——首次登录传一次就会写进配置表（{@code plug.apple.username} /
     * {@code plug.apple.password}），之后直接空 body 调用就是用库里保存的账号密码登录。</p>
     * <p><b>默认每次都强制重新登录</b>：不传 force（或传 true）时无条件写登录请求，即使数据卷里
     * 已有登录态也会重来一遍。只有确实想复用现有登录态时才显式传 {@code force=false}。</p>
     *
     * @param body 请求体，可空：{@code username}、{@code password}（不传则用库里保存的）、{@code force}（默认 true）
     */
    @PostMapping("/apple/login")
    public AjaxResult appleLogin(@RequestBody(required = false) HashMap<String, Object> body) {
        String username = text(body, "username");
        String password = text(body, "password");
        // 默认强制重登：只有显式传 force=false / "0" 才复用已有登录态
        boolean force = !isFalse(text(body, "force"));
        AppleWrapperLoginResult result = appleMusicHander.login(username, password, force);
        return result.isOk() ? AjaxResult.success(result.getMessage(), result) : AjaxResult.error(result.getError(), result);
    }

    /**
     * 提交手机收到的 Apple 2FA 验证码
     * <p>参数从请求体（JSON）取：{@code {"code":"123456"}}</p>
     *
     * @param body 请求体，可空
     */
    @PostMapping("/apple/verifyCode")
    public AjaxResult appleVerifyCode(@RequestBody(required = false) HashMap<String, Object> body) {
        AppleWrapperCodeResult result = appleMusicHander.verifyCode(text(body, "code"));
        return result.isOk() ? AjaxResult.success(result.getMessage(), result) : AjaxResult.error(result.getError(), result);
    }

    /**
     * 取 body 里的值转字符串：前端可能传 true / 123456（数字）而不是字符串，统一按文本处理
     */
    private static String text(HashMap<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 宽松解析布尔值：JSON 里可能是 true / "true" / "1"，前端序列化不统一
     */
    private static boolean isTrue(String value) {
        return value != null && ("true".equalsIgnoreCase(value.trim()) || "1".equals(value.trim()));
    }

    /**
     * 宽松解析布尔「否」：只有显式传 false / "false" / "0" 才是 false；没传、传空、传其它值一律算 true。
     * 用于登录接口默认强制重登——想复用旧登录态必须显式表态。
     */
    private static boolean isFalse(String value) {
        return value != null && ("false".equalsIgnoreCase(value.trim()) || "0".equals(value.trim()));
    }

    /**
     * 读取 Apple token：临时 token（dev，约 1 小时过期）与长期 token（music）
     */
    @GetMapping("/apple/getToken")
    public AjaxResult getAppleToken() {
        AppleWrapperToken token = appleMusicHander.getWrapperToken();
        return token.isOk() ? AjaxResult.success("成功", token) : AjaxResult.error(token.getError(), token);
    }

    /**
     * 读取 Apple token 并写回插件配置（plug.apple.token / plug.apple.mediausertoken）
     */
    @GetMapping("/apple/refreshToken")
    public AjaxResult refreshAppleToken() {
        return appleMusicHander.refreshToken()
                ? AjaxResult.success("成功")
                : AjaxResult.error("刷新失败，请先确认已完成登录，且 plug.apple.wrapperdata 挂载了 wrapper-lite 的数据卷");
    }

    /**
     * 判断插件是否开启（配置缺失时按未开启处理，避免空指针）
     */
    private boolean isPlugOpen(SetConfigEnum setConfigEnum) {
        SqConfig sqConfig = SqConfigCache.getSqConfig(setConfigEnum);
        if (sqConfig == null || StringUtils.isBlank(sqConfig.getConfigValue())) {
            return false;
        }
        return DbBooleanConvert.YES.getBooleanValue().toString().equals(sqConfig.getConfigValue());
    }

}
