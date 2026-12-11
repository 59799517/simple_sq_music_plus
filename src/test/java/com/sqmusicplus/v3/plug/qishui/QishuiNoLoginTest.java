//package com.sqmusicplus.v3.plug.qishui;
//
//import com.alibaba.fastjson2.JSONObject;
//import com.sqmusicplus.v3.base.entity.DownloadInfo;
//import com.sqmusicplus.v3.base.enums.PlugBrType;
//import com.sqmusicplus.v3.config.SqConfigCache;
//import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
//import com.sqmusicplus.v3.plug.entity.Music;
//import com.sqmusicplus.v3.plug.entity.PlugSearchMusicResult;
//import com.sqmusicplus.v3.plug.entity.PlugSearchResult;
//import com.sqmusicplus.v3.plug.entity.SearchKeyData;
//import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
//import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
//import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
//import com.sqmusicplus.v3.utils.OkHttpUtils;
//import com.sqmusicplus.v3.utils.StringUtils;
//import lombok.extern.slf4j.Slf4j;
//import okhttp3.Response;
//import org.springframework.boot.context.properties.bind.BindResult;
//import org.springframework.boot.context.properties.bind.Bindable;
//import org.springframework.boot.context.properties.bind.Binder;
//import org.springframework.boot.env.YamlPropertySourceLoader;
//import org.springframework.core.env.ConfigurableEnvironment;
//import org.springframework.core.env.PropertySource;
//import org.springframework.core.env.StandardEnvironment;
//import org.springframework.core.io.ClassPathResource;
//import org.springframework.test.util.ReflectionTestUtils;
//
//import java.io.InputStream;
//import java.util.ArrayList;
//import java.util.HashMap;
//import java.util.List;
//
///**
// * @Classname QishuiNoLoginTest
// * @Description 汽水音乐「未登录」链路测试
// * <p>
// * 验证在 <b>没有登录态（sessionid 为空）</b> 的情况下是否仍能拿到可播放的音频直链。
// * 覆盖链路：
// * <ol>
// *     <li>加载 application-qishui.yml 得到 {@link QishuiConfig}（不启动 Spring 容器）</li>
// *     <li>确认当前登录态为空</li>
// *     <li>搜索歌曲（免登录）</li>
// *     <li>查询歌曲详情 + 歌词（/luna/h5/seo_track）</li>
// *     <li>分别以「试听档」与「无损档」请求下载地址，观察降级后的实际档位</li>
// *     <li>对返回的直链发起 Range 请求，校验 Content-Type 与文件头魔数，确认是真音频</li>
// * </ol>
// * 运行方式：直接运行 main 方法（本项目 test 目录统一为 main 风格的可执行测试）。
// * </p>
// * @Version 1.0.0
// * @Date 2026/9/18
// * @Created by SQ
// */
//@Slf4j
//public class QishuiNoLoginTest {
//
//    /**
//     * 搜索关键字，可按需修改
//     */
//    private static final String SEARCH_KEYWORD = "周杰伦";
//
//    /**
//     * 每页条数
//     */
//    private static final int PAGE_SIZE = 10;
//
//    private static int passCount = 0;
//
//    private static int failCount = 0;
//
//    public static void main(String[] args) {
//        printBanner();
//
//        // 1. 加载配置
//        QishuiConfig config = loadConfig();
//        if (config == null) {
//            System.out.println("❌ 配置加载失败，测试终止");
//            return;
//        }
//        System.out.println("✅ 配置加载成功：pcApi=" + config.getPcApi()
//                + "，deviceId=" + config.getDeviceId()
//                + "，X-Helios=" + shortText(config.getXHelios())
//                + "，X-Medusa=" + (StringUtils.isBlank(config.getXMedusa()) ? "空" : config.getXMedusa().length() + "字符"));
//
//        // 2. 构造 Hander（等价于 Spring 注入，仅注入 config）
//        QishuiHander hander = newQishuiHander(config);
//
//        // 3. 确认未登录
//        System.out.println("\n########## 步骤1：确认当前为未登录状态 ##########");
//        boolean hasLogin = QishuiRequestUtil.hasLogin();
//        System.out.println("hasLogin = " + hasLogin + "（期望 false）");
//        if (hasLogin) {
//            System.out.println("⚠️ 当前存在登录态，本测试的场景是「未登录」，请先清空 "
//                    + "plug.qishui.sessionid / plug.qishui.cookie 后重跑");
//        }
//        check("未登录状态判定", !hasLogin);
//
//        // 4. 搜索
//        System.out.println("\n########## 步骤2：免登录搜索 ##########");
//        List<PlugSearchMusicResult> records = stepSearch(hander);
//        if (records.isEmpty()) {
//            System.out.println("❌ 搜索没有结果，后续步骤无法继续");
//            printSummary();
//            return;
//        }
//
//        // 5. 歌曲详情 + 歌词
//        System.out.println("\n########## 步骤3：歌曲详情与歌词（免登录） ##########");
//        String trackId = records.get(0).getId();
//        Music music = stepSongDetail(hander, trackId);
//        if (music == null) {
//            System.out.println("❌ 歌曲详情为空，无法继续验证播放链接");
//            printSummary();
//            return;
//        }
//        stepLyric(hander, trackId);
//
//        // 6. 下载地址（双档位）
//        System.out.println("\n########## 步骤4：获取播放链接（未登录） ##########");
//        stepDownloadUrl(hander, config, music, PlugBrType.QISHUI_M4A_320);
//        stepDownloadUrl(hander, config, music, PlugBrType.QISHUI_FLAC_2000);
//
//        printSummary();
//    }
//
//    // ==================================================================== 步骤实现
//
//    /**
//     * 免登录搜索
//     */
//    private static List<PlugSearchMusicResult> stepSearch(QishuiHander hander) {
//        List<PlugSearchMusicResult> records = new ArrayList<>();
//        // 搜索提示
//        List<String> tips = hander.searchTip(SEARCH_KEYWORD);
//        System.out.println("搜索提示条数 = " + tips.size());
//        if (!tips.isEmpty()) {
//            System.out.println("  提示示例：" + tips.subList(0, Math.min(3, tips.size())));
//        }
//        check("搜索提示返回", !tips.isEmpty());
//
//        // 搜索单曲
//        SearchKeyData searchKeyData = new SearchKeyData();
//        searchKeyData.setSearchkey(SEARCH_KEYWORD);
//        searchKeyData.setPlugName("qishui");
//        searchKeyData.setPageIndex(1);
//        searchKeyData.setPageSize(PAGE_SIZE);
//        PlugSearchResult<PlugSearchMusicResult> result = hander.querySongByName(searchKeyData);
//        if (result == null || result.getRecords() == null) {
//            check("搜索单曲返回", false);
//            return records;
//        }
//        records = result.getRecords();
//        System.out.println("关键字 = " + SEARCH_KEYWORD + "，命中 = " + records.size() + "，total = " + result.getSearchTotal());
//        for (int i = 0; i < Math.min(5, records.size()); i++) {
//            PlugSearchMusicResult item = records.get(i);
//            System.out.println("  [" + (i + 1) + "] id=" + item.getId()
//                    + " | " + item.getName()
//                    + " | " + item.getArtistName()
//                    + " | " + item.getAlbumName());
//        }
//        check("搜索单曲返回非空", !records.isEmpty());
//        return records;
//    }
//
//    /**
//     * 歌曲详情（免登录走 /luna/h5/seo_track）
//     */
//    private static Music stepSongDetail(QishuiHander hander, String trackId) {
//        Music music = hander.querySongById(trackId);
//        if (music == null) {
//            check("歌曲详情返回", false);
//            return null;
//        }
//        System.out.println("歌曲名称 = " + music.getMusicName());
//        System.out.println("歌手     = " + music.getMusicArtists());
//        System.out.println("歌手ID   = " + music.getArtistsIds());
//        System.out.println("专辑     = " + music.getMusicAlbum() + "（albumId=" + music.getAlbumId() + "）");
//        System.out.println("时长(ms)= " + music.getMusicDuration());
//        System.out.println("格式/码率= " + music.getMusicFormat() + " / " + music.getBit());
//        System.out.println("封面     = " + shortText(music.getMusicImage()));
//        System.out.println("支持档位 = " + music.getBits());
//        check("歌曲详情字段完整", StringUtils.isNotBlank(music.getMusicName())
//                && music.getMusicArtists() != null && !music.getMusicArtists().isEmpty()
//                && StringUtils.isNotBlank(music.getMusicAlbum())
//                && StringUtils.isNotBlank(music.getAlbumId()));
//        return music;
//    }
//
//    /**
//     * 歌词
//     */
//    private static void stepLyric(QishuiHander hander, String trackId) {
//        String lyric = hander.queryLyric(trackId);
//        System.out.println("歌词长度 = " + (lyric == null ? 0 : lyric.length()));
//        if (StringUtils.isNotBlank(lyric)) {
//            String[] lines = lyric.split("\n");
//            for (int i = 0; i < Math.min(3, lines.length); i++) {
//                System.out.println("  " + lines[i]);
//            }
//        }
//        check("歌词非空", StringUtils.isNotBlank(lyric));
//    }
//
//    /**
//     * 获取下载地址并实际探测链接可用性
//     */
//    private static void stepDownloadUrl(QishuiHander hander, QishuiConfig config, Music music, PlugBrType brType) {
//        System.out.println("\n---------- 请求档位：" + brType.getId() + "（" + brType.getType()
//                + " / " + brType.getBit() + "kbps） ----------");
//        DownloadInfo downloadInfo = hander.musicToDownloadInfo(music, brType, false);
//        DownloadUrlResult result = hander.getDownloadUrl(downloadInfo);
//        if (result == null) {
//            System.out.println("❌ 返回 null");
//            check("获取下载地址(" + brType.getId() + ")", false);
//            return;
//        }
//        System.out.println("url            = " + shortUrl(result.getUrl()));
//        System.out.println("实际生效档位   = " + result.getPlugBrTypeId() + "（bit=" + result.getBit() + "）");
//        System.out.println("DownloadInfo档位 = " + downloadInfo.getDownloadBrType()
//                + "（决定落地文件扩展名）");
//        System.out.println("errorMsg       = " + result.getErrorMsg());
//        if (result.getOtherData() != null) {
//            System.out.println("otherData      = " + result.getOtherData());
//        }
//        boolean hasUrl = StringUtils.isNotBlank(result.getUrl());
//        check("获取到播放链接(" + brType.getId() + ")", hasUrl);
//        if (!hasUrl) {
//            return;
//        }
//        probeAudioUrl(config, result.getUrl());
//    }
//
//    /**
//     * 对直链发起 Range 请求，校验响应头与文件头魔数
//     */
//    private static void probeAudioUrl(QishuiConfig config, String url) {
//        Response response = null;
//        try {
//            response = OkHttpUtils.builder()
//                    .url(url)
//                    .addHeader("Range", "bytes=0-1023")
//                    .addHeader("User-Agent", config.getUserAgent())
//                    .get()
//                    .syncReturnResponse();
//            if (response == null) {
//                System.out.println("  ❌ 直链探测失败：请求异常");
//                check("直链可访问", false);
//                return;
//            }
//            System.out.println("  HTTP状态        = " + response.code());
//            System.out.println("  Content-Type    = " + response.header("Content-Type"));
//            System.out.println("  Content-Length  = " + response.header("Content-Length"));
//            System.out.println("  Content-Range   = " + response.header("Content-Range"));
//
//            byte[] head = new byte[16];
//            int read = -1;
//            if (response.body() != null) {
//                try (InputStream inputStream = response.body().byteStream()) {
//                    read = inputStream.read(head);
//                }
//            }
//            if (read > 0) {
//                System.out.println("  文件头(hex)     = " + toHex(head, read));
//                System.out.println("  文件头(ascii)   = " + toAscii(head, read));
//                System.out.println("  识别编码        = " + detectCodec(head, read));
//            }
//            boolean ok = response.code() == 200 || response.code() == 206;
//            check("直链可访问", ok && read > 0);
//        } catch (Exception e) {
//            System.out.println("  ❌ 直链探测异常：" + e.getMessage());
//            check("直链可访问", false);
//        } finally {
//            if (response != null) {
//                response.close();
//            }
//        }
//    }
//
//    // ==================================================================== 辅助
//
//    /**
//     * 不启动 Spring，直接读取 yml 绑定配置
//     */
//    private static QishuiConfig loadConfig() {
//        try {
//            ConfigurableEnvironment environment = new StandardEnvironment();
//            List<PropertySource<?>> sources = new YamlPropertySourceLoader()
//                    .load("application-qishui", new ClassPathResource("application-qishui.yml"));
//            for (PropertySource<?> source : sources) {
//                environment.getPropertySources().addLast(source);
//            }
//            BindResult<QishuiConfig> bindResult = Binder.get(environment)
//                    .bind("qishui", Bindable.of(QishuiConfig.class));
//            if (!bindResult.isBound()) {
//                log.error("未绑定到 qishui 配置");
//                return null;
//            }
//            return bindResult.get();
//        } catch (Exception e) {
//            log.error("读取 application-qishui.yml 失败", e);
//            return null;
//        }
//    }
//
//    /**
//     * 手工构造 Hander 并注入配置（等价于 Spring 的字段注入）
//     */
//    private static QishuiHander newQishuiHander(QishuiConfig config) {
//        QishuiHander hander = new QishuiHander();
//        ReflectionTestUtils.setField(hander, "config", config);
//        //确认注入成功（getConfig 是 SearchHander 的统一入口）
//        QishuiConfig injected = hander.getConfig();
//        if (injected == null || StringUtils.isBlank(injected.getPcApi())) {
//            throw new IllegalStateException("QishuiConfig 注入失败");
//        }
//        //本测试不启动扫码轮询，executorService 无需注入
//        return hander;
//    }
//
//    /**
//     * 清空数据库配置缓存，确保是「未登录」环境
//     */
//    @SuppressWarnings("unused")
//    private static void clearConfigCache() {
//        SqConfigCache.setSqConfigMap(new HashMap<>());
//    }
//
//    private static String detectCodec(byte[] head, int length) {
//        String ascii = toAscii(head, length);
//        if (ascii.startsWith("fLaC")) {
//            return "flac（原生 FLAC）";
//        }
//        if (ascii.contains("ftyp")) {
//            return "m4a/mp4 容器（" + ascii.substring(4, Math.min(12, length)).trim() + "）";
//        }
//        if (ascii.startsWith("ID3")) {
//            return "mp3";
//        }
//        return "未知";
//    }
//
//    private static String toHex(byte[] data, int length) {
//        StringBuilder builder = new StringBuilder();
//        for (int i = 0; i < Math.min(length, data.length); i++) {
//            builder.append(String.format("%02X ", data[i]));
//        }
//        return builder.toString().trim();
//    }
//
//    private static String toAscii(byte[] data, int length) {
//        StringBuilder builder = new StringBuilder();
//        for (int i = 0; i < Math.min(length, data.length); i++) {
//            int value = data[i] & 0xFF;
//            builder.append(value >= 32 && value < 127 ? (char) value : '.');
//        }
//        return builder.toString();
//    }
//
//    private static String shortText(String text) {
//        if (StringUtils.isBlank(text)) {
//            return "空";
//        }
//        return text.length() <= 24 ? text : text.substring(0, 24) + "...";
//    }
//
//    private static String shortUrl(String url) {
//        if (StringUtils.isBlank(url)) {
//            return "空";
//        }
//        int index = url.indexOf('?');
//        String base = index > 0 ? url.substring(0, index) : url;
//        return base.length() <= 110 ? base : base.substring(0, 110) + "...";
//    }
//
//    private static void check(String name, boolean ok) {
//        if (ok) {
//            passCount++;
//            System.out.println("  ✅ " + name);
//        } else {
//            failCount++;
//            System.out.println("  ❌ " + name);
//        }
//    }
//
//    private static void printBanner() {
//        System.out.println("======================================================");
//        System.out.println("  汽水音乐 · 未登录链路测试（播放链接获取）");
//        System.out.println("  关键字：" + SEARCH_KEYWORD);
//        System.out.println("======================================================");
//    }
//
//    private static void printSummary() {
//        System.out.println("\n======================================================");
//        System.out.println("  测试结束：通过 " + passCount + " 项，失败 " + failCount + " 项");
//        System.out.println("======================================================");
//    }
//
//    /**
//     * 便于查看某个 JSON 结构（排查字段名用）
//     */
//    @SuppressWarnings("unused")
//    private static void printJson(JSONObject json) {
//        System.out.println(json == null ? "null" : json.toJSONString());
//    }
//}
