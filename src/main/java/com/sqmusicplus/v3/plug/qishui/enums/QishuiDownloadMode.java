//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.enums;

// import com.sqmusicplus.v3.utils.StringUtils;

// /**
//  * @Classname QishuiDownloadMode
//  * @Description 汽水音乐「下载通道模式」。
//  * <p>
//  * 2026-12-16 实测：PC 客户端与安卓共用同一个 {@code /luna/media_v2} 取链接口
//  * （缓存 video_model 结构完全一致：video_list / spade_a / kid / dy_q 签名）。差别仅在
//  * 客户端用 native 动态签名头 + PC 扫码 sessionid（已被服务端拒 1000006），而本项目用
//  * 纯 Java 复刻的 {@code X-Gorgon} + Android App sessionid（短信登录，纯请求）即可拿到
//  * 同一份完整档位（含 lossless FLAC）。因此 android / pc / auto 三个模式现共用同一套
//  * 纯 Java 完整链路，客户端完全无需打开：
//  * </p>
//  * <ol>
//  *     <li>{@link #ANDROID} —— media_v2 完整链路：{@code X-Gorgon} 签名 + App 端 sessionid，
//  *     可拿 VIP 整曲 / 无损 FLAC / 320k。</li>
//  *     <li>{@link #PC} —— 优先与安卓相同的 media_v2 完整链路（可下无损）；仅当未配置 App
//  *     sessionid 时才回落 {@code /luna/h5/**} Web Cookie 免费音源兜底。注意不再是旧版
//  *     "H5/Web 模式"。</li>
//  * </ol>
//  * <p>
//  * {@link #AUTO}（默认）：优先 media_v2 完整曲库，失败回落 H5 免费音源。
//  * 三个模式均不需要 root 手机 / 插手机 / Frida / 打开 PC 客户端。
//  * </p>
//  *
//  * @Version 1.0.0
//  * @Date 2026/12/16
//  * @Created by SQ
//  */
// public enum QishuiDownloadMode {

//     /**
//      * 自动：先试 media_v2 完整曲库，失败回落 H5 免费音源。
//      */
//     AUTO("auto", "自动（media_v2 优先，回落 Web）"),

//     /**
//      * media_v2 完整链路：X-Gorgon + App sessionid，支持 VIP 整曲 / 无损 FLAC。
//      */
//     ANDROID("android", "安卓 App 通道（media_v2 完整链路，VIP/无损）"),

//     /**
//      * PC 通道：优先走与安卓相同的 media_v2 完整链路（可无损），无 App sessionid 时回落 H5 免费音源。
//      */
//     PC("pc", "PC 通道（media_v2 完整链路，可无损；无 App 登录态时回落 H5）");

//     private final String value;
//     private final String describe;

//     QishuiDownloadMode(String value, String describe) {
//         this.value = value;
//         this.describe = describe;
//     }

//     public String getValue() {
//         return value;
//     }

//     public String getDescribe() {
//         return describe;
//     }

//     /**
//      * 按配置值解析模式，兼容别名与大小写；无法识别时返回 {@link #AUTO}。
//      * <p>别名：{@code app}=ANDROID，{@code web}=PC，{@code default}=AUTO。</p>
//      */
//     public static QishuiDownloadMode from(String value) {
//         if (StringUtils.isBlank(value)) {
//             return AUTO;
//         }
//         String normalized = value.trim().toLowerCase();
//         switch (normalized) {
//             case "android":
//             case "app":
//                 return ANDROID;
//             case "pc":
//             case "web":
//                 return PC;
//             case "auto":
//             case "default":
//             default:
//                 return AUTO;
//         }
//     }
// }
