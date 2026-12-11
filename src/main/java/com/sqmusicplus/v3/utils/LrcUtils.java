package com.sqmusicplus.v3.utils;


import cn.hutool.core.util.ReUtil;
import com.sqmusicplus.v3.plug.kw.entity.MusicInfoResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * @Classname LrcUtils
 * @Description 歌词工具类
 * @Version 1.0.0
 * @Date 2022/5/31 9:42
 * @Created by SQ
 */

public class LrcUtils {


    public static final String PAIR_FMT = "<%s,%s>";



    /**
     * 酷我歌词转为lrc歌词
     * @param krcList 酷我歌词
     * @param album 专辑名称
     * @param artist 歌手名称
     * @param songName 歌曲名称
     * @return lrc歌词
     */
   public static String krcTolrc (List<MusicInfoResult.DataDTO.LrclistDTO> krcList, String album, String artist, String songName){
//        String lineLyric = lrclistDTO.getLineLyric();
//        String time = lrclistDTO.getTime();
        StringBuffer stringBuffer = new StringBuffer();
        stringBuffer.append("[ti:"+songName+"]\n" +
            "[ar:"+artist+"]\n" +
            "[al:"+album+"]\n" +
            "[by: SqMusic-kw]\n" +
            "[offset:0]\n");
        krcList.forEach(e->{
            String time = e.getTime();
            String s = KugoulyricTimeToLrcTimeStr(time);
            stringBuffer.append("["+s+"]"+e.getLineLyric()+"\n");
        });
      return stringBuffer.toString();
    }

    /**
     * 酷我歌词时间转换
     * @param time 酷我歌词的时间戳
     * @return lrc 时间戳
     */
    public static String KugoulyricTimeToLrcTimeStr(String time){
        String[] split = time.split("\\.");
        int seconds =0 ;
        try {
            seconds=Integer.parseInt(split[0]);
        } catch (NumberFormatException e) {
            seconds=0;
        }
        int microseconds =0 ;
        try {
            microseconds=Integer.parseInt(split[1]);
        } catch (NumberFormatException e) {
            microseconds=0;
        }
        //分
        int minute =0;
        try {
            minute=(seconds/60);
        } catch (Exception e) {
            minute=0;
        }
        //秒
        seconds=seconds%60;
        //微秒
        int  milliseconds =0;
        //毫秒
        microseconds=Integer.parseInt(split[1]);
        milliseconds = (microseconds/1000);
//        microseconds=microseconds%1000;
        return String.format("%02d:%02d.%03d",minute,seconds,milliseconds);

    }

    public static  String mgLrcTolrc(String lrc){
        //歌曲信息
        String[] split = lrc.split("\r\n");
        StringBuffer stringBuffer = new StringBuffer();
        try {
            stringBuffer.append("[ti:"+split[1]+"]\n" +
                    "[by: SqMusic-mg]\n" +
                    "[offset:0]\n");
        } catch (Exception e) {
        }
        for (int i = 4; i < split.length; i++) {
            stringBuffer.append(split[i]);
        }
        return stringBuffer.toString();


    }


    /**
     * 解析酷我的偏移值
     * @param lrc
     * @return
     */
    public static String parseKuwoLyricOffset(String lrc){
        // 解析酷我的偏移值
        int offset = 1, offset2 = 1;
        String kuwoValStr = ReUtil.getGroup1("\\[kuwo:(\\d+)\\]", lrc);
        if (StringUtils.isNotBlank(kuwoValStr)) {
            int kuwoVal = Integer.parseInt(kuwoValStr, 8);
            offset = kuwoVal / 10;
            offset2 = kuwoVal % 10;
        }
        // 解析逐字歌词
        String lineTimeExp = "\\[\\d+:\\d+(?:[.:]\\d+)?\\]";
        String[] lsp = lrc.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String l : lsp) {
            List<String> s1List = ReUtil.findAllGroup1("<(\\d+),-?\\d+>", l);
            if (s1List.isEmpty()) sb.append(l);
            else {
                List<String> s2List = ReUtil.findAllGroup1("<\\d+,(-?\\d+)>", l);
                // 行时间
                String lineTimeStr = ReUtil.getGroup0(lineTimeExp, l);
                sb.append(lineTimeStr);
                String[] sp = removeFirstEmpty(l.replaceFirst(lineTimeExp, "").split("<\\d+,-?\\d+>", -1));
                for (int k = 0, s = s1List.size(); k < s; k++) {
                    int n1 = Integer.parseInt(s1List.get(k));
                    int n2 = Integer.parseInt(s2List.get(k));
                    int wordStartTime = Math.abs((n1 + n2) / (offset * 2));
                    int wordDuration = Math.abs((n1 - n2) / (offset2 * 2));
                    sb.append(String.format(PAIR_FMT, wordStartTime, wordDuration));
                    sb.append(sp[k]);
                }
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    public static String  splitLyrics(String lrc){
        String lineTimeExp = "\\[\\d+:\\d+(?:[.:]\\d+)?\\]";
        // 分离歌词和翻译
        String[] sp = lrc.split("\n");
        StringBuilder sb = new StringBuilder();
        boolean hasTrans = false;
        int s = sp.length;
        for (int j = 0; j < s; j++) {
            String sentence = sp[j], nextSentence = j + 1 < s ? sp[j + 1] : null;
            // 歌词中带有翻译时，最后一句是翻译直接跳过
            if (hasTrans && StringUtils.isEmpty(nextSentence)) break;
            String time = ReUtil.getGroup0(lineTimeExp, sentence);
            if (StringUtils.isEmpty(time)) {
                sb.append(sentence).append("\n");
                continue;
            }
            String nextTime = null;
            if (StringUtils.isNotEmpty(nextSentence)) nextTime = ReUtil.getGroup0(lineTimeExp, nextSentence);
            // 歌词中带有翻译，有多个 time 相同的歌词时取不重复的第二个
            if (!time.equals(nextTime)) sb.append(sentence).append("\n");
            else hasTrans = true;
        }
//    return sb.toString();
        return   sb.toString().replaceAll("<\\d+,-?\\d+>", "");
    }

    public static String  splitTranslation(String lrc){
        StringBuilder sb = new StringBuilder();
        boolean  hasTrans = false;

        String lineTimeExp = "\\[\\d+:\\d+(?:[.:]\\d+)?\\]";
        // 分离歌词和翻译
        String[] sp = lrc.split("\n");
        int s = sp.length;

        String lastTime = null;
        for (int i = 0; i < s; i++) {
            String sentence = sp[i], nextSentence = i + 1 < s ? sp[i + 1] : null;
            String time = ReUtil.getGroup0(lineTimeExp, sentence);
            if (StringUtils.isEmpty(time)) continue;
            String nextTime = null;
            if (StringUtils.isNotEmpty(nextSentence)) nextTime = ReUtil.getGroup0(lineTimeExp, nextSentence);
            // 歌词中带有翻译，有多个 time 相同的歌词时取重复的第一个；最后一句也是翻译
            if (hasTrans && nextTime == null || time.equals(nextTime)) {
                sb.append(lastTime);
                sb.append(sentence.replaceFirst(lineTimeExp, ""));
                sb.append("\n");
                hasTrans = true;
            }
            lastTime = time;
        }
        return   sb.toString().replaceAll("<\\d+,-?\\d+>", "");
    }





    /**
     * 返回子数组在原数组中的位置
     *
     * @param array
     * @param subArray
     * @return
     */
    public static int indexOf(byte[] array, byte[] subArray) {
        int[] next = calculateNext(subArray);
        int i = 0, j = 0, len = array.length, sLen = subArray.length;
        while (i < len && j < sLen) {
            if (array[i] == subArray[j]) {
                i++;
                j++;
            } else {
                if (j > 0) j = next[j - 1];
                else i++;
            }
        }
        if (j == sLen) return i - j;
        return -1;
    }
    private static int[] calculateNext(byte[] array) {
        int i = 1, j = 0, len = array.length;
        int[] next = new int[len];
        while (i < len) {
            if (array[i] == array[j]) {
                next[i] = j + 1;
                i++;
                j++;
            } else if (j > 0) {
                j = next[j - 1];
            } else {
                next[i] = 0;
                i++;
            }
        }
        return next;
    }

    /**
     * 删除字符串数组中第一个位置上的空值
     *
     * @param array
     * @return
     */
    public static String[] removeFirstEmpty(String[] array) {
        int len = array.length;
        if (len == 0 || StringUtils.isNotBlank(array[0])) return array;
        return Arrays.copyOfRange(array, 1, len);
    }

    /**
     * ttml歌词转化
     * @param ttmlContent ttl歌词
     * @param album 专辑名称
     * @param artist 艺术家名称
     * @param songName 歌曲名称
     * @return lrc歌词
     */

    public static String convertTtmlToLrc(String ttmlContent, String album, String artist, String songName){
        StringBuffer stringBuffer = new StringBuffer();
        stringBuffer.append("[ti:"+songName+"]\n" +
                "[ar:"+artist+"]\n" +
                "[al:"+album+"]\n" +
                "[by: SqMusic-apple]\n" +
                "[offset:0]\n");
        String s = convertTtmlToLrc(ttmlContent);
        stringBuffer.append(s);
        return stringBuffer.toString();
    }
    
    /**
     * Tidal 歌词添加元数据头部
     * @param lrcContent LRC 歌词内容（带时间戳）
     * @param album 专辑名称
     * @param artist 艺术家名称
     * @param songName 歌曲名称
     * @return 带元数据头部的 LRC 歌词
     */
    public static String addTidalLrcHeader(String lrcContent, String album, String artist, String songName) {
        if (lrcContent == null || lrcContent.isEmpty()) {
            return lrcContent;
        }
        
        StringBuffer stringBuffer = new StringBuffer();
        stringBuffer.append("[ti:"+songName+"]\n")
                   .append("[ar:"+artist+"]\n")
                   .append("[al:"+album+"]\n")
                   .append("[by: SqMusic-tidal]\n")
                   .append("[offset:0]\n")
                   .append(lrcContent);
        
        return stringBuffer.toString();
    }
    
    /**
     * 将TTML格式歌词转换为LRC格式歌词 (兼容TTML和TTML2格式)
     * @param ttmlContent TTML格式歌词内容
     * @return LRC格式歌词内容
     */
    public static String convertTtmlToLrc(String ttmlContent) {
        // 首先尝试使用原来的DOM解析方式处理标准TTML格式
        try {
            StringBuilder lrcContent = new StringBuilder();
            
            // 解析TTML内容
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document document = builder.parse(new ByteArrayInputStream(ttmlContent.getBytes(StandardCharsets.UTF_8)));

            // 获取所有p标签（歌词行）
            NodeList pNodes = document.getElementsByTagName("p");

            for (int i = 0; i < pNodes.getLength(); i++) {
                Element pElement = (Element) pNodes.item(i);

                // 获取开始时间
                String beginTime = pElement.getAttribute("begin");
                // 获取结束时间（可选）
                String endTime = pElement.getAttribute("end");
                // 获取歌词文本
                String text = pElement.getTextContent();

                // 将TTML时间格式转换为LRC时间格式
                String lrcTime = convertTtmlTimeToLrcTime(beginTime);

                // 添加到LRC内容中
                lrcContent.append("[").append(lrcTime).append("]").append(text).append("\n");
            }
            
            // 只有当解析到内容时才返回，否则尝试另一种方式
            if (lrcContent.length() > 0) {
                return lrcContent.toString();
            }
        } catch (Exception e) {
            // 继续尝试其他解析方式
        }
        
        // 如果DOM解析失败或没有解析到内容，尝试提取<body>标签内容并重新解析
        try {
            // 查找<body>标签
            int bodyStart = ttmlContent.indexOf("<body");
            if (bodyStart != -1) {
                // 找到<body>标签的结束位置
                int bodyEnd = ttmlContent.lastIndexOf("</body>");
                if (bodyEnd != -1) {
                    // 提取<body>部分的内容
                    String bodyContent = ttmlContent.substring(bodyStart, bodyEnd + 7); // +7 是 "</body>" 的长度
                    
                    // 创建一个包含提取内容的完整TTML文档
                    String extractedTtml = "<tt xmlns=\"http://www.w3.org/ns/ttml\">" + 
                                          bodyContent + 
                                          "</tt>";
                    
                    // 使用已有的方法解析提取出的<body>内容
                    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                    DocumentBuilder builder = factory.newDocumentBuilder();
                    Document document = builder.parse(new ByteArrayInputStream(extractedTtml.getBytes(StandardCharsets.UTF_8)));
                    
                    // 获取所有p标签（歌词行）
                    NodeList pNodes = document.getElementsByTagName("p");
                    StringBuilder lrcContent = new StringBuilder();

                    for (int i = 0; i < pNodes.getLength(); i++) {
                        Element pElement = (Element) pNodes.item(i);

                        // 获取开始时间
                        String beginTime = pElement.getAttribute("begin");
                        // 获取结束时间（可选）
                        String endTime = pElement.getAttribute("end");
                        // 获取歌词文本
                        String text = pElement.getTextContent();

                        // 将TTML时间格式转换为LRC时间格式
                        String lrcTime = convertTtmlTimeToLrcTime(beginTime);

                        // 添加到LRC内容中
                        lrcContent.append("[").append(lrcTime).append("]").append(text).append("\n");
                    }
                    
                    if (lrcContent.length() > 0) {
                        return lrcContent.toString();
                    }
                }
            }
        } catch (Exception e) {
            // 继续尝试其他解析方式
        }
        
        // 如果所有方式都失败，返回原始内容
        return ttmlContent;
    }

    /**
     * 将TTML时间格式转换为double数值（秒）
     * <p>TTML 的 clock time 允许省略高位，Apple 的歌词就是这样混着给的：
     * {@code 27.549}（不足 1 分钟，直接是秒）、{@code 1:01.308}（分:秒.毫秒）、
     * {@code 1:01:01.308}（时:分:秒.毫秒）。老代码一律按「第一段是小时」解析，
     * 于是 {@code 1:01.308} 被算成 1 小时 1 分 308 秒，整首歌从第 1 分钟起时间轴全错。</p>
     *
     * @param ttmlTime TTML 时间字符串
     * @return 时间（秒）
     */
    private static double convertTtmlTimeToDouble(String ttmlTime) {
        if (ttmlTime == null) {
            return 0.0;
        }
        try {
            String time = ttmlTime.trim();
            if (time.isEmpty()) {
                return 0.0;
            }
            // 偏移量后缀：h / ms / s
            if (time.endsWith("h")) {
                return Double.parseDouble(time.substring(0, time.length() - 1)) * 3600;
            }
            if (time.endsWith("ms")) {
                return Double.parseDouble(time.substring(0, time.length() - 2)) / 1000;
            }
            if (time.endsWith("s")) {
                return Double.parseDouble(time.substring(0, time.length() - 1));
            }
            // 纯秒数
            if (!time.contains(":")) {
                return Double.parseDouble(time);
            }
            // 时钟格式：从高位往低位乘 60 累加，2 段就是 mm:ss，3 段就是 hh:mm:ss
            double totalSeconds = 0;
            for (String part : time.split(":")) {
                totalSeconds = totalSeconds * 60 + Double.parseDouble(part.trim());
            }
            return totalSeconds;
        } catch (Exception e) {
            return 0.0;
        }
    }

    /**
     * 将TTML时间格式转换为LRC时间格式
     * TTML格式: 27.549 / 1:01.308 / 00:01:01.308 或 61.123s
     * LRC格式: 00:27.54
     * @param ttmlTime TTML时间字符串
     * @return LRC时间字符串
     */
    private static String convertTtmlTimeToLrcTime(String ttmlTime) {
        double totalSeconds = convertTtmlTimeToDouble(ttmlTime);
        if (totalSeconds < 0) {
            totalSeconds = 0;
        }
        int minutes = (int) (totalSeconds / 60);
        int seconds = (int) (totalSeconds - minutes * 60);
        // LRC 只到厘秒，四舍五入后要处理 99.6 -> 进位
        int centiseconds = (int) Math.round((totalSeconds - minutes * 60 - seconds) * 100);
        if (centiseconds >= 100) {
            centiseconds -= 100;
            seconds++;
            if (seconds >= 60) {
                seconds -= 60;
                minutes++;
            }
        }
        return String.format("%02d:%02d.%02d", minutes, seconds, centiseconds);
    }



}
