//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import java.io.ByteArrayOutputStream;
// import java.nio.charset.StandardCharsets;
// import java.security.MessageDigest;

// /**
//  * 汽水音乐 App 端 {@code X-Gorgon}（0x8404 版）纯 Java 签名实现
//  * <p>
//  * 由 {@code libmetasec_ml.so}（base+0x2598f0 加密主函数）逆向还原，并与真机 Frida
//  * 现场签名样本逐字节比对通过（本 App 22.0.0 / TikTok 新版样本均吻合）。算法：
//  * </p>
//  * <pre>
//  * 输入 20 字节 = MD5(query)[0:4]
//  *              + MD5(body)[0:4]（无 body 时 4 字节 0）
//  *              + 4 字节 0
//  *              + 4 字节版本常量 {0x00, 0x05, 0x0a, 0x04}
//  *              + 4 字节大端时间戳（秒）
//  * 8 字节 key = {0x4a, H4, 0x16, H3, 0x47, 0x6c, H5, H2}
//  *   （26 字节 raw 头部 = 84 04 H2 H3 H4 H5，本 App 固定头为 84 04 40 29 04 05）
//  * 1) 变种 KSA：S=0..255; j=0; for i in 0..255 { j=(j+S[i]+key[i&7])&0xff; S[i]=S[j]; }
//  * 2) 变种 PRGA：i=0; j=0; 每个字节 { i=(i+1)&0xff; j=(j+S[i])&0xff; t=S[j]; S[i]=t; out^=S[(t+t)&0xff]; }
//  * 3) handle 混淆（20 字节逐字节原位更新）：
//  *      x=nibbleSwap(b[i]); y=b[(i+1)%20]; c=x^y; d=rbit8(c); e=d^20; b[i]=~e
//  * 输出 = 84 04 H2 H3 H4 H5 + hex(handle 后的 20 字节)，共 26 字节（52 位 hex）。
//  * </pre>
//  * <p>
//  * 服务端只校验时间戳新鲜度与载荷一致性，头部 H2/H3 可固定为 40 29（key 由头部推导，
//  * 自洽即可），因此纯 Java 可脱机生成合法签名，无需手机或 App。
//  * </p>
//  */
// public final class XGorgon {

//     /** 本 App 22.0.0 固定 raw 头部：84 04 H2 H3 H4 H5 */
//     private static final int[] HEADER = {0x84, 0x04, 0x40, 0x29, 0x04, 0x05};
//     /** 本 App 的版本常量（对应 20 字节输入的 [12..15]） */
//     private static final int[] VERSION_CONST = {0x00, 0x05, 0x0a, 0x04};
//     /** 固定 key 部分（其余字节由头部 H2/H3/H4/H5 推导） */
//     private static final int[] KEY_FIXED = {0x4a, 0x16, 0x47, 0x6c};

//     private XGorgon() {
//     }

//     /**
//      * 生成 X-Gorgon 头（52 位小写 hex）
//      *
//      * @param query 请求 URL 的原始 query 串（不含前导 '?'，且与真正发送的 query 完全一致）
//      * @param ts    秒级时间戳（须与 X-Khronos 一致）
//      * @param body  请求体字节（GET/无 body 传 null 或空数组）
//      * @return 26 字节 X-Gorgon 的 hex 串
//      */
//     public static String gorgon(String query, long ts, byte[] body) {
//         return gorgon(query, ts, body, HEADER);
//     }

//     /**
//      * 指定 raw 头部（84 04 H2 H3 H4 H5）的签名重载，用于回归比对；生产固定使用 {@link #HEADER}
//      */
//     public static String gorgon(String query, long ts, byte[] body, int[] header) {
//         byte[] md5q = md5((query == null ? "" : query).getBytes(StandardCharsets.UTF_8));
//         byte[] stub = (body == null || body.length == 0) ? new byte[16] : md5(body);
//         byte[] inp = new byte[20];
//         System.arraycopy(md5q, 0, inp, 0, 4);
//         if (body != null && body.length > 0) {
//             System.arraycopy(stub, 0, inp, 4, 4);
//         }
//         for (int i = 0; i < 4; i++) {
//             inp[12 + i] = (byte) VERSION_CONST[i];
//         }
//         inp[16] = (byte) ((ts >>> 24) & 0xff);
//         inp[17] = (byte) ((ts >>> 16) & 0xff);
//         inp[18] = (byte) ((ts >>> 8) & 0xff);
//         inp[19] = (byte) (ts & 0xff);

//         int h2 = header[2], h3 = header[3], h4 = header[4], h5 = header[5];
//         int[] key = {KEY_FIXED[0], h4, KEY_FIXED[1], h3, KEY_FIXED[2], KEY_FIXED[3], h5, h2};
//         int[] s = ksa(key);
//         byte[] x = prgaXor(s, inp);
//         byte[] y = handle(x);

//         StringBuilder sb = new StringBuilder(64);
//         sb.append("8404");
//         sb.append(String.format("%02x%02x%02x%02x", h2, h3, h4, h5));
//         for (byte b : y) {
//             sb.append(String.format("%02x", b & 0xff));
//         }
//         return sb.toString();
//     }

//     /**
//      * X-SS-STUB：请求体 MD5 的大写 hex（无 body 时返回空串）
//      */
//     public static String ssStub(byte[] body) {
//         if (body == null || body.length == 0) {
//             return "";
//         }
//         return hexUpper(md5(body));
//     }

//     private static int[] ksa(int[] key) {
//         int[] s = new int[256];
//         for (int i = 0; i < 256; i++) {
//             s[i] = i;
//         }
//         int j = 0;
//         for (int i = 0; i < 256; i++) {
//             j = (j + s[i] + key[i & 7]) & 0xff;
//             s[i] = s[j];
//         }
//         return s;
//     }

//     private static byte[] prgaXor(int[] s, byte[] data) {
//         byte[] out = data.clone();
//         int i = 0, j = 0;
//         for (int n = 0; n < out.length; n++) {
//             i = (i + 1) & 0xff;
//             j = (j + s[i]) & 0xff;
//             int t = s[j];
//             s[i] = t;
//             out[n] ^= (byte) s[(t + t) & 0xff];
//         }
//         return out;
//     }

//     private static byte[] handle(byte[] data) {
//         int n = data.length;
//         byte[] b = data.clone();
//         for (int i = 0; i < n; i++) {
//             int v = b[i] & 0xff;
//             v = ((v >> 4) | (v << 4)) & 0xff;
//             int y = b[(i + 1) % n] & 0xff;
//             int c = v ^ y;
//             int d = Integer.reverse(c) >>> 24;
//             int e = d ^ n;
//             b[i] = (byte) (~e & 0xff);
//         }
//         return b;
//     }

//     static byte[] md5(byte[] data) {
//         try {
//             return MessageDigest.getInstance("MD5").digest(data);
//         } catch (Exception e) {
//             throw new IllegalStateException("MD5 unavailable", e);
//         }
//     }

//     private static String hexUpper(byte[] data) {
//         StringBuilder sb = new StringBuilder(data.length * 2);
//         for (byte b : data) {
//             sb.append(String.format("%02X", b & 0xff));
//         }
//         return sb.toString();
//     }

//     /**
//      * 仅用于本地自测/诊断：返回 20 字节签名中间量
//      */
//     public static byte[] debugInput(String query, long ts, byte[] body) {
//         ByteArrayOutputStream bos = new ByteArrayOutputStream();
//         byte[] md5q = md5((query == null ? "" : query).getBytes(StandardCharsets.UTF_8));
//         byte[] stub = (body == null || body.length == 0) ? new byte[16] : md5(body);
//         bos.write(md5q, 0, 4);
//         if (body != null && body.length > 0) {
//             bos.write(stub, 0, 4);
//         } else {
//             bos.write(new byte[4], 0, 4);
//         }
//         bos.write(new byte[4], 0, 4);
//         for (int v : VERSION_CONST) {
//             bos.write(v);
//         }
//         bos.write((int) ((ts >>> 24) & 0xff));
//         bos.write((int) ((ts >>> 16) & 0xff));
//         bos.write((int) ((ts >>> 8) & 0xff));
//         bos.write((int) (ts & 0xff));
//         return bos.toByteArray();
//     }
// }
