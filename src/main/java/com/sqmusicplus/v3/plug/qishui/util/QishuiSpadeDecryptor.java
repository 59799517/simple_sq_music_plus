//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import com.sqmusicplus.v3.utils.StringUtils;

// import java.nio.charset.StandardCharsets;
// import java.util.Arrays;
// import java.util.Base64;

// /**
//  * @Classname QishuiSpadeDecryptor
//  * @Description 汽水音乐 playAuth(spade_a) 密钥解析工具
//  * <p>
//  * 移植自 musicdl 的 {@code SodaMusicClient} / {@code sodautils.SpadeDecryptor}，
//  * 并同时满足 qishui-api {@code audioDecryptor.js} 的解析规则。
//  * 由 {@link QishuiAudioDecryptor} 在解密加密音源时调用。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// public class QishuiSpadeDecryptor {

//     private static final byte[] SPADE_MAGIC = {(byte) 0xFA, (byte) 0x55};

//     private QishuiSpadeDecryptor() {
//     }

//     /**
//      * 统计 int 的二进制中 1 的个数（SWAR，等价于 Python 版 bitcount）
//      */
//     public static int bitCount(int n) {
//         int m = n - ((n >>> 1) & 0x55555555);
//         m = (m & 0x33333333) + ((m >>> 2) & 0x33333333);
//         return (((m + (m >>> 4)) & 0x0F0F0F0F) * 0x01010101) >>> 24;
//     }

//     /**
//      * base36 解码：0-9 → 0-9，a-z → 10-35，其余返回 0xFF
//      */
//     public static int decodeBase36(byte c) {
//         int value = c & 0xFF;
//         if (value >= 48 && value <= 57) {
//             return value - 48;
//         }
//         if (value >= 97 && value <= 122) {
//             return value - 97 + 10;
//         }
//         return 0xFF;
//     }

//     /**
//      * spade 内层混淆还原
//      *
//      * @param spadeKey 已去除首字节与尾部 padding 的数据
//      * @return 还原后的字节数组
//      */
//     public static byte[] decryptSpadeInner(byte[] spadeKey) {
//         byte[] buffer = new byte[SPADE_MAGIC.length + spadeKey.length];
//         System.arraycopy(SPADE_MAGIC, 0, buffer, 0, SPADE_MAGIC.length);
//         System.arraycopy(spadeKey, 0, buffer, SPADE_MAGIC.length, spadeKey.length);

//         byte[] result = new byte[spadeKey.length];
//         for (int i = 0; i < spadeKey.length; i++) {
//             int value = ((spadeKey[i] & 0xFF) ^ (buffer[i] & 0xFF)) - bitCount(i) - 21;
//             if (value < 0) {
//                 //对齐 Python 的 v % 255（结果为非负）
//                 value = Math.floorMod(value, 255);
//             }
//             result[i] = (byte) value;
//         }
//         return result;
//     }

//     /**
//      * 从 playAuth / spade_a 中解出 AES 密钥（32 位十六进制）
//      *
//      * @param playAuth 汽水返回的 PlayAuth 或 spade_a
//      * @return 十六进制密钥；解析失败返回 null
//      */
//     public static String extractKey(String playAuth) {
//         if (StringUtils.isBlank(playAuth)) {
//             return null;
//         }
//         byte[] data;
//         try {
//             //与 Python base64.b64decode 行为对齐：忽略非字母表字符
//             data = Base64.getMimeDecoder().decode(playAuth.trim());
//         } catch (Exception e) {
//             return null;
//         }
//         if (data.length < 3) {
//             return null;
//         }
//         int paddingLength = ((data[0] & 0xFF) ^ (data[1] & 0xFF) ^ (data[2] & 0xFF)) - 48;
//         if (paddingLength < 0 || data.length < paddingLength + 2) {
//             return null;
//         }
//         int innerStart = 1;
//         int innerEnd = data.length - paddingLength;
//         if (innerEnd <= innerStart) {
//             return null;
//         }
//         byte[] tmp = decryptSpadeInner(Arrays.copyOfRange(data, innerStart, innerEnd));
//         if (tmp.length == 0) {
//             return null;
//         }
//         int skipBytes = decodeBase36(tmp[0]);
//         int endIndex = 1 + (data.length - paddingLength - 2) - skipBytes;
//         if (endIndex <= 1 || endIndex > tmp.length) {
//             return null;
//         }
//         return new String(tmp, 1, endIndex - 1, StandardCharsets.UTF_8);
//     }

//     /**
//      * 判断是否是合法的十六进制 AES 密钥（长度偶数即可，通常为 32 位）
//      */
//     public static boolean isHexKey(String key) {
//         if (StringUtils.isBlank(key)) {
//             return false;
//         }
//         String value = key.trim();
//         if (value.length() % 2 != 0) {
//             return false;
//         }
//         for (int i = 0; i < value.length(); i++) {
//             char c = value.charAt(i);
//             boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
//             if (!hex) {
//                 return false;
//             }
//         }
//         return true;
//     }

//     /**
//      * 十六进制转字节数组
//      *
//      * @param hex 十六进制字符串
//      * @return 字节数组；非法返回 null
//      */
//     public static byte[] hexToBytes(String hex) {
//         if (!isHexKey(hex)) {
//             return null;
//         }
//         String value = hex.trim();
//         byte[] result = new byte[value.length() / 2];
//         for (int i = 0; i < result.length; i++) {
//             result[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
//         }
//         return result;
//     }
// }
