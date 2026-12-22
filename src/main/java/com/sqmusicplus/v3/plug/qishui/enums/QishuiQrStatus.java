//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.enums;

// import com.sqmusicplus.v3.utils.StringUtils;

// /**
//  * @Classname QishuiQrStatus
//  * @Description 汽水音乐扫码登录状态
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// public enum QishuiQrStatus {

//     /**
//      * 等待扫码
//      */
//     NEW("new", "等待扫码"),
//     /**
//      * 已扫码等待手机端确认
//      */
//     SCANNED("scanned", "已扫码待确认"),
//     /**
//      * 已确认登录
//      */
//     CONFIRMED("confirmed", "已确认登录"),
//     /**
//      * 二维码已过期
//      */
//     EXPIRED("expired", "二维码已过期"),
//     /**
//      * 其他未知状态
//      */
//     OTHER("other", "未知状态"),
//     /**
//      * 无正在进行的二维码
//      */
//     STOP("stop", "无正在进行的二维码");

//     private final String value;
//     private final String describe;

//     QishuiQrStatus(String value, String describe) {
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
//      * 根据汽水返回的 status 字符串解析状态
//      *
//      * @param status 汽水返回的 status（new / scanned / confirmed / expired ...）
//      * @return 对应状态，无法识别时返回 {@link #OTHER}
//      */
//     public static QishuiQrStatus valueOfStatus(String status) {
//         if (StringUtils.isBlank(status)) {
//             return OTHER;
//         }
//         String normalized = status.trim().toLowerCase();
//         for (QishuiQrStatus item : values()) {
//             if (item.value.equals(normalized)) {
//                 return item;
//             }
//         }
//         //兼容部分实现返回数字状态：1=待扫码 2=已扫码 3=已确认 4=已过期
//         switch (normalized) {
//             case "1":
//                 return NEW;
//             case "2":
//                 return SCANNED;
//             case "3":
//                 return CONFIRMED;
//             case "4":
//                 return EXPIRED;
//             default:
//                 return OTHER;
//         }
//     }
// }
