//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.AllArgsConstructor;
// import lombok.Data;

// import java.util.ArrayList;
// import java.util.List;
// import java.util.regex.Matcher;
// import java.util.regex.Pattern;

// /**
//  * @Classname QishuiLyricParser
//  * @Description 汽水音乐歌词解析
//  * <p>
//  * 汽水返回的是「逐字歌词」，格式形如：
//  * <pre>
//  * [0,3000]&lt;0,500,0&gt;你&lt;500,500,0&gt;好
//  * </pre>
//  * 行首 [行开始毫秒,行持续毫秒]，行内 &lt;字偏移毫秒,字持续毫秒,标记&gt;文本。
//  * 本类参照 musicdl 的 {@code SodaTimedLyricsParser.tolrclinelevel} 将其转换为标准 LRC。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// public class QishuiLyricParser {

//     /**
//      * 逐字歌词行： [行开始毫秒,行持续毫秒]
//      */
//     private static final Pattern LINE_PATTERN = Pattern.compile("^\\[(\\d+),(\\d+)\\]");

//     /**
//      * 逐字歌词字： <字偏移毫秒,字持续毫秒,标记>
//      */
//     private static final Pattern TOKEN_PATTERN = Pattern.compile("<(\\d+),(\\d+),(\\d+)>");

//     /**
//      * 标准 LRC 时间标签： [mm:ss] 或 [mm:ss.xx]
//      */
//     private static final Pattern LRC_PATTERN = Pattern.compile("\\[\\d{1,3}:\\d{1,2}([.:]\\d{1,3})?]");

//     private QishuiLyricParser() {
//     }

//     /**
//      * 转换为标准 LRC 文本
//      *
//      * @param content 汽水返回的 lyric.content
//      * @return LRC 文本；输入为空返回空串，无法识别时原样返回避免歌词丢失
//      */
//     public static String toLrc(String content) {
//         if (StringUtils.isBlank(content)) {
//             return "";
//         }
//         String normalized = normalize(content);
//         if (isStandardLrc(normalized)) {
//             return normalized;
//         }
//         List<TimedLine> lines = parseTimedLyrics(normalized);
//         if (lines.isEmpty()) {
//             return normalized;
//         }
//         StringBuilder builder = new StringBuilder();
//         for (TimedLine line : lines) {
//             if (StringUtils.isBlank(line.getText())) {
//                 continue;
//             }
//             builder.append('[').append(formatMs(line.getLineStartMs())).append(']')
//                     .append(line.getText()).append('\n');
//         }
//         return builder.toString();
//     }

//     /**
//      * 解析逐字歌词为按行结构
//      *
//      * @param text 逐字歌词文本
//      * @return 行结构列表，无法解析返回空列表
//      */
//     public static List<TimedLine> parseTimedLyrics(String text) {
//         List<TimedLine> result = new ArrayList<>();
//         if (StringUtils.isBlank(text)) {
//             return result;
//         }
//         String normalized = normalize(text);
//         for (String rawLine : normalized.split("\n")) {
//             if (rawLine == null) {
//                 continue;
//             }
//             String trimmed = rawLine.replace("\r", "").strip();
//             if (trimmed.isEmpty()) {
//                 continue;
//             }
//             Matcher lineMatcher = LINE_PATTERN.matcher(trimmed);
//             if (!lineMatcher.find()) {
//                 continue;
//             }
//             long lineStart;
//             long lineDuration;
//             try {
//                 lineStart = Long.parseLong(lineMatcher.group(1));
//                 lineDuration = Long.parseLong(lineMatcher.group(2));
//             } catch (NumberFormatException e) {
//                 continue;
//             }
//             String rest = trimmed.substring(lineMatcher.end());
//             result.add(new TimedLine(lineStart, lineDuration, extractText(rest)));
//         }
//         return result;
//     }

//     /**
//      * 提取纯文本（去除所有逐字标签，按顺序拼接）
//      */
//     public static String toPlainText(String text) {
//         StringBuilder builder = new StringBuilder();
//         for (TimedLine line : parseTimedLyrics(text)) {
//             if (StringUtils.isBlank(line.getText())) {
//                 continue;
//             }
//             if (builder.length() > 0) {
//                 builder.append('\n');
//             }
//             builder.append(line.getText());
//         }
//         return builder.toString();
//     }

//     /**
//      * 毫秒转 LRC 时间标签内容（mm:ss.xx，厘秒）
//      */
//     public static String formatMs(long ms) {
//         if (ms < 0) {
//             ms = 0;
//         }
//         long minutes = ms / 60000L;
//         long seconds = (ms % 60000L) / 1000L;
//         long centis = (ms % 1000L) / 10L;
//         return String.format("%02d:%02d.%02d", minutes, seconds, centis);
//     }

//     /**
//      * 判断是否已经是标准 LRC（含 [mm:ss] 或 [mm:ss.xx] 标签）
//      */
//     public static boolean isStandardLrc(String content) {
//         return StringUtils.isNotBlank(content) && LRC_PATTERN.matcher(content).find();
//     }

//     /**
//      * 还原被转义的尖括号
//      */
//     private static String normalize(String content) {
//         return content.replace("\\u003C", "<").replace("\\u003E", ">");
//     }

//     /**
//      * 从行内文本中提取逐字标签之间的可见文本
//      */
//     private static String extractText(String rest) {
//         if (StringUtils.isBlank(rest)) {
//             return "";
//         }
//         List<Integer> starts = new ArrayList<>();
//         List<Integer> ends = new ArrayList<>();
//         Matcher tokenMatcher = TOKEN_PATTERN.matcher(rest);
//         while (tokenMatcher.find()) {
//             starts.add(tokenMatcher.start());
//             ends.add(tokenMatcher.end());
//         }
//         if (starts.isEmpty()) {
//             return rest;
//         }
//         StringBuilder builder = new StringBuilder();
//         for (int i = 0; i < starts.size(); i++) {
//             int segmentStart = ends.get(i);
//             int segmentEnd = (i + 1 < starts.size()) ? starts.get(i + 1) : rest.length();
//             if (segmentEnd <= segmentStart) {
//                 continue;
//             }
//             builder.append(rest, segmentStart, segmentEnd);
//         }
//         return builder.toString();
//     }

//     /**
//      * 逐字歌词的单行结构
//      */
//     @Data
//     @AllArgsConstructor
//     public static class TimedLine {
//         /**
//          * 行开始时间（毫秒）
//          */
//         private long lineStartMs;
//         /**
//          * 行持续时间（毫秒）
//          */
//         private long lineDurationMs;
//         /**
//          * 行文本
//          */
//         private String text;
//     }
// }
