//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.sqmusicplus.v3.plug.qishui.util.QishuiAudioDecryptor;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiSpadeDecryptor;
// import lombok.extern.slf4j.Slf4j;

// import java.io.*;
// import java.net.HttpURLConnection;
// import java.net.URL;
// import java.nio.charset.StandardCharsets;
// import java.nio.file.*;
// import java.util.ArrayList;
// import java.util.List;

// /**
//  * 汽水音乐 PC 客户端缓存取链 → 下载 → 解密 工具（批处理）。
//  *
//  * 原理：PC 客户端（定制 Electron）播放/预取歌曲时，会把官方 media_v2 返回的完整 video_model
//  * 以明文 JSON 写入 %APPDATA%/SodaMusic/LunaCacheV2/entries.db。其中含各档位（包括 lossless FLAC）
//  * 的 main_url + spade_a + kid。这些 URL 带签名且有效期较长，下载服务认签名、不认客户端 UI 的
//  * SVIP 权益拦截。因此无需复刻 PC 客户端动态签名，即可把缓存里已有的无损档取出并解密成真 FLAC。
//  *
//  * 前置：先用 src/test/resources/qishui/pc_cache_extract.py 从 entries.db 导出 JSON。
//  *
//  * 用法：
//  *   java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
//  *        com.sqmusicplus.v3.plug.qishui.QishuiPcCacheExtract <entries.json> <输出目录> [只取前N首]
//  */
// @Slf4j
// public class QishuiPcCacheExtract {

//     /** 与 python 脚本输出一致的输入条目 */
//     public static class Entry {
//         String vid;
//         Number duration;
//         String quality;
//         String codec;
//         Number bitrate;
//         Number size;
//         String url;
//         String backup;
//         String spade_a;
//         String kid;
//         Boolean encrypted;
//     }

//     public static void main(String[] args) throws Exception {
//         if (args.length < 2) {
//             log.error("usage: QishuiPcCacheExtract <entries.json> <outputDir> [limit]");
//             return;
//         }
//         Path jsonPath = Paths.get(args[0]);
//         Path outDir = Paths.get(args[1]);
//         Files.createDirectories(outDir);
//         int limit = args.length > 2 ? Integer.parseInt(args[2]) : Integer.MAX_VALUE;

//         List<Entry> entries = parseSimpleJson(new String(Files.readAllBytes(jsonPath), StandardCharsets.UTF_8));
//         log.info("载入 {} 条缓存取链记录，输出目录 {}", entries.size(), outDir.toAbsolutePath());

//         int ok = 0, fail = 0;
//         for (int i = 0; i < entries.size() && i < limit; i++) {
//             Entry e = entries.get(i);
//             String tag = String.format("%02d_%s_%s", i + 1,
//                     e.vid == null ? "unknown" : e.vid.substring(Math.max(0, e.vid.length() - 8)),
//                     e.quality == null ? "track" : e.quality);
//             Path cipher = outDir.resolve(tag + ".cipher.mp4");
//             Path output = outDir.resolve(tag + (e.codec != null && e.codec.toLowerCase().contains("flac") ? ".flac" : ".m4a"));
//             try {
//                 String hexKey = QishuiSpadeDecryptor.extractKey(e.spade_a);
//                 log.info("[{}] vid={} dur={}s br={} codec={} hexKey={}",
//                         tag, e.vid, e.duration, e.bitrate, e.codec, hexKey);

//                 // 下载（失败自动切备用 URL）
//                 download(e.url, cipher);
//                 if (Files.size(cipher) < 1024) {
//                     if (e.backup != null && !e.backup.isEmpty()) {
//                         log.warn("[{}] 主 URL 内容过小，切换备用 URL", tag);
//                         download(e.backup, cipher);
//                     }
//                 }
//                 log.info("[{}] 下载完成 {} bytes", tag, Files.size(cipher));

//                 // 解密
//                 QishuiAudioDecryptor.DecryptResult r =
//                         QishuiAudioDecryptor.decryptFile(cipher.toString(), e.spade_a, output.toString());
//                 if (r.isSuccess()) {
//                     ok++;
//                     log.info("[{}] 解密成功 codec={} samples={} -> {}", tag, r.getCodec(), r.getSampleCount(), output);
//                     Files.deleteIfExists(cipher);
//                 } else {
//                     fail++;
//                     log.error("[{}] 解密失败: {}", tag, r.getErrorMsg());
//                 }
//             } catch (Exception ex) {
//                 fail++;
//                 log.error("[{}] 处理失败: {}", tag, ex.getMessage(), ex);
//             }
//         }
//         log.info("完成：成功 {} / 失败 {}", ok, fail);
//     }

//     private static void download(String urlStr, Path dest) throws IOException {
//         HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
//         conn.setRequestMethod("GET");
//         conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12)");
//         conn.setConnectTimeout(20000);
//         conn.setReadTimeout(30000);
//         int code = conn.getResponseCode();
//         if (code < 200 || code >= 300) {
//             throw new IOException("HTTP " + code + " for " + urlStr);
//         }
//         try (InputStream in = conn.getInputStream(); OutputStream out = Files.newOutputStream(dest)) {
//             byte[] buf = new byte[64 * 1024];
//             int n;
//             while ((n = in.read(buf)) != -1) {
//                 out.write(buf, 0, n);
//             }
//         } finally {
//             conn.disconnect();
//         }
//     }

//     /** 极简 JSON 数组解析（只处理 python 脚本产出的扁平字符串/数字/布尔字段，避免引入额外依赖） */
//     private static List<Entry> parseSimpleJson(String json) {
//         List<Entry> list = new ArrayList<>();
//         json = json.trim();
//         if (!json.startsWith("[")) return list;
//         // 按顶层 {} 切分对象
//         int depth = 0;
//         boolean inStr = false;
//         char prev = 0;
//         int start = -1;
//         List<String> objs = new ArrayList<>();
//         for (int i = 0; i < json.length(); i++) {
//             char c = json.charAt(i);
//             if (inStr) {
//                 if (c == '"' && prev != '\\') inStr = false;
//             } else {
//                 if (c == '"') inStr = true;
//                 else if (c == '{') { if (depth == 0) start = i; depth++; }
//                 else if (c == '}') { depth--; if (depth == 0 && start >= 0) { objs.add(json.substring(start, i + 1)); start = -1; } }
//             }
//             prev = c;
//         }
//         for (String obj : objs) {
//             Entry e = new Entry();
//             e.vid = str(obj, "vid");
//             e.duration = num(obj, "duration");
//             e.quality = str(obj, "quality");
//             e.codec = str(obj, "codec");
//             e.bitrate = num(obj, "bitrate");
//             e.size = num(obj, "size");
//             e.url = str(obj, "url");
//             e.backup = str(obj, "backup");
//             e.spade_a = str(obj, "spade_a");
//             e.kid = str(obj, "kid");
//             e.encrypted = bool(obj, "encrypted");
//             list.add(e);
//         }
//         return list;
//     }

//     private static String str(String obj, String key) {
//         String pat = "\"" + key + "\"";
//         int i = obj.indexOf(pat);
//         if (i < 0) return null;
//         i = obj.indexOf(':', i + pat.length());
//         if (i < 0) return null;
//         i++;
//         while (i < obj.length() && Character.isWhitespace(obj.charAt(i))) i++;
//         if (i >= obj.length() || obj.charAt(i) == 'n') return null; // null
//         if (obj.charAt(i) != '"') return null;
//         int end = obj.indexOf('"', i + 1);
//         return end < 0 ? null : obj.substring(i + 1, end).replace("\\/", "/");
//     }

//     private static Number num(String obj, String key) {
//         String s = str(obj, key);
//         if (s == null) {
//             String pat = "\"" + key + "\"";
//             int i = obj.indexOf(pat);
//             if (i < 0) return null;
//             i = obj.indexOf(':', i + pat.length()) + 1;
//             while (i < obj.length() && Character.isWhitespace(obj.charAt(i))) i++;
//             int j = i;
//             while (j < obj.length() && (Character.isDigit(obj.charAt(j)) || obj.charAt(j) == '.' || obj.charAt(j) == '-')) j++;
//             if (j == i) return null;
//             s = obj.substring(i, j);
//         }
//         try {
//             if (s.contains(".")) return Double.parseDouble(s);
//             return Long.parseLong(s);
//         } catch (Exception e) { return null; }
//     }

//     private static Boolean bool(String obj, String key) {
//         String pat = "\"" + key + "\"";
//         int i = obj.indexOf(pat);
//         if (i < 0) return null;
//         i = obj.indexOf(':', i + pat.length()) + 1;
//         String tail = obj.substring(i).trim();
//         if (tail.startsWith("true")) return true;
//         if (tail.startsWith("false")) return false;
//         return null;
//     }
// }
