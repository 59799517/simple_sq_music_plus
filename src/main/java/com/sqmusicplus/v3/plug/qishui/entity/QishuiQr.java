//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.entity;

// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.Data;
// import lombok.experimental.Accessors;

// import java.io.Serializable;

// /**
//  * @Classname QishuiQr
//  * @Description 汽水音乐登录二维码
//  * <p>
//  * 汽水 /passport/web/get_qrcode/ 返回的 data.qrcode 已经是完整的
//  * data:image/png;base64,xxx 形式，这里同时保留原始串与拆解后的 mimeType / base64Data，
//  * 便于前端直接展示，也便于后端按需拼接。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// @Data
// @Accessors(chain = true)
// public class QishuiQr implements Serializable {

//     private static final long serialVersionUID = 1L;

//     /**
//      * 二维码 token（轮询扫码状态时使用）
//      */
//     private String token;

//     /**
//      * 二维码图片完整 data url（data:image/png;base64,xxx）
//      */
//     private String qrcode;

//     /**
//      * 二维码索引地址（汽水返回，用于落地页跳转）
//      */
//     private String qrcodeIndexUrl;

//     /**
//      * 扫码内容 / 落地页地址（供二维码扫描或浏览器打开）
//      */
//     private String scanUrl;

//     /**
//      * 过期时间（秒级时间戳）
//      */
//     private Long expireTime;

//     /**
//      * 提示文案（例如：请使用「抖音 APP」扫码验证）
//      */
//     private String copywriting;

//     /**
//      * 图片 mimeType（例如 image/png）
//      */
//     private String mimeType;

//     /**
//      * 纯 base64 数据（不含 data url 前缀）
//      */
//     private String base64Data;

//     /**
//      * 首次请求二维码时下发的 Cookie，轮询时需要回传
//      */
//     private String cookie;

//     /**
//      * 重试次数
//      */
//     private Integer retryCount;

//     /**
//      * 获取可直接用于前端展示的 data url
//      */
//     public String toDataUrl() {
//         if (StringUtils.isNotBlank(qrcode)) {
//             return qrcode;
//         }
//         if (StringUtils.isNotBlank(base64Data)) {
//             String mime = StringUtils.isBlank(mimeType) ? "image/png" : mimeType;
//             return "data:" + mime + ";base64," + base64Data;
//         }
//         return "";
//     }
// }
