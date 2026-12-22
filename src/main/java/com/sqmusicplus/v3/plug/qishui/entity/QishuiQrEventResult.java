//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.entity;

// import com.sqmusicplus.v3.plug.qishui.enums.QishuiQrStatus;
// import lombok.Data;
// import lombok.experimental.Accessors;

// import java.io.Serializable;

// /**
//  * @Classname QishuiQrEventResult
//  * @Description 汽水音乐扫码事件结果（对应 QQMusicQrEventResult）
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// @Data
// @Accessors(chain = true)
// public class QishuiQrEventResult implements Serializable {

//     private static final long serialVersionUID = 1L;

//     /**
//      * 扫码状态枚举
//      */
//     private QishuiQrStatus qrCodeLoginEvents;

//     /**
//      * 汽水原始状态字符串
//      */
//     private String status;

//     /**
//      * 登录 sessionid（确认登录后有值）
//      */
//     private String sessionid;

//     /**
//      * 完整 Cookie（确认登录后有值）
//      */
//     private String rawCookie;

//     /**
//      * 本次轮询对应的二维码信息
//      */
//     private QishuiQr qishuiQr;
// }
