//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.PlugBrType;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
// import com.sqmusicplus.v3.plug.entity.Album;
// import com.sqmusicplus.v3.plug.entity.Artists;
// import com.sqmusicplus.v3.plug.entity.Music;
// import com.sqmusicplus.v3.plug.entity.PlugSearchAlbumResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchArtistResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchMusicResult;
// import com.sqmusicplus.v3.plug.entity.PlugSearchResult;
// import com.sqmusicplus.v3.plug.entity.SearchKeyData;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQr;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiQrEventResult;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiSession;
// import com.sqmusicplus.v3.plug.qishui.enums.QishuiQrStatus;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
// import com.sqmusicplus.v3.utils.OkHttpUtils;
// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.extern.slf4j.Slf4j;
// import okhttp3.Response;
// import org.springframework.boot.context.properties.bind.BindResult;
// import org.springframework.boot.context.properties.bind.Bindable;
// import org.springframework.boot.context.properties.bind.Binder;
// import org.springframework.boot.env.YamlPropertySourceLoader;
// import org.springframework.core.env.ConfigurableEnvironment;
// import org.springframework.core.env.PropertySource;
// import org.springframework.core.env.StandardEnvironment;
// import org.springframework.core.io.ClassPathResource;
// import org.springframework.test.util.ReflectionTestUtils;

// import java.io.InputStream;
// import java.util.ArrayList;
// import java.util.HashMap;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.concurrent.ExecutorService;
// import java.util.concurrent.Executors;

// /**
//  * @Classname QishuiSelfTest
//  * @Description 汽水音乐插件接口自测（不启动 Spring 容器，直接跑 main）
//  * <p>
//  * 覆盖 {@link QishuiHander} 全部对外接口：
//  * <ol>
//  *     <li>基础：插件名 / 配置注入 / 初始化</li>
//  *     <li>搜索：搜索提示、歌曲、歌手、专辑（上游 PC 搜索需登录态）</li>
//  *     <li>详情：歌曲（H5 SEO）+ 歌词、专辑（分享页）、歌手（分享页）、专辑曲目</li>
//  *     <li>下载：单曲播放地址（m4a / flac 双档位）、专辑批量、歌手批量</li>
//  *     <li>登录：二维码获取、扫码状态轮询、登录状态、用户信息、我的歌单/收藏</li>
//  *     <li>直链探测：Range 请求 + 文件头魔数，确认拿到的是真音频</li>
//  * </ol>
//  * 运行方式：IDE 直接运行 main，或
//  * {@code mvn -o test-compile} 后 {@code java -cp <classpath> com.sqmusicplus.v3.plug.qishui.QishuiSelfTest}。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/12/12
//  * @Created by SQ
//  */
// @Slf4j
// public class QishuiSelfTest {

//     /**
//      * 搜索关键字
//      */
//     private static final String SEARCH_KEYWORD = "周杰伦";

//     /**
//      * 测试用曲目 id（《仙剑奇侠志》，VIP 可下载但可免登录播放 free 档）
//      */
//     private static final String TEST_TRACK_ID = "7659315262824351760";

//     /**
//      * 测试用专辑 id（上曲所属专辑）
//      */
//     private static final String TEST_ALBUM_ID = "7659315110452414481";

//     /**
//      * 测试用歌手 id（音频怪物）
//      */
//     private static final String TEST_ARTIST_ID = "6815478183429670913";

//     /**
//      * 测试用歌单 id（原神全部曲目，59 首，用于验证 PC 歌单分页）
//      */
//     private static final String TEST_PLAYLIST_ID = "7434476168507637799";

//     /**
//      * 自测结果：接口 / 场景 / 是否正常 / 备注
//      */
//     private static final List<String[]> RESULT_ROWS = new ArrayList<>();

//     public static void main(String[] args) {
//         log.info("==================== 汽水音乐插件接口自测 ====================");
//         log.info("测试曲目={}，专辑={}，歌手={}，关键字={}",
//                 TEST_TRACK_ID, TEST_ALBUM_ID, TEST_ARTIST_ID, SEARCH_KEYWORD);

//         //1. 配置加载（直接读 yml，不启动 Spring）
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             log.error("application-qishui.yml 绑定失败，自测终止");
//             return;
//         }
//         //扫码轮询用短有效期，避免测试进程被轮询线程拖住
//         config.setQrExpireSeconds(5);
//         config.setQrPollIntervalMs(1000L);
//         log.info("配置加载成功：pcApi={}，shareHost={}，aid={}，deviceId={}",
//                 config.getPcApi(), config.getMusicShareHost(), config.getAid(), config.getDeviceId());

//         //2. 造出「未登录」的配置缓存 + 注入依赖
//         prepareUnloginConfigCache();
//         QishuiHander hander = newQishuiHander(config);

//         //3. 逐项自测
//         testBase(hander);
//         testSearch(hander);
//         testSongDetail(hander);
//         testAlbumAndArtist(hander);
//         testDownload(hander);
//         testLogin(hander);

//         //4. 汇总
//         printSummary();
//     }

//     // ==================================================================== 基础

//     private static void testBase(QishuiHander hander) {
//         log.info("---------- 基础接口 ----------");
//         long start = System.currentTimeMillis();
//         String plugName = hander.getPlugName();
//         boolean ok = "qishui".equals(plugName);
//         record("getPlugName", "返回插件名", ok, "实际=" + plugName, start);
//         record("getConfig", "配置注入", hander.getConfig() != null && StringUtils.isNotBlank(hander.getConfig().getPcApi()),
//                 "pcApi=" + (hander.getConfig() == null ? "null" : hander.getConfig().getPcApi()), start);
//         record("hasLogin", "未登录环境判定", !QishuiRequestUtil.hasLogin(), "期望 false", start);

//         start = System.currentTimeMillis();
//         boolean init = hander.initPlug();
//         record("initPlug", "插件初始化", init, "未登录也应为 true", start);
//     }

//     // ==================================================================== 搜索

//     private static void testSearch(QishuiHander hander) {
//         log.info("---------- 搜索接口（上游 PC 搜索需登录态） ----------");

//         long start = System.currentTimeMillis();
//         List<String> tips = hander.searchTip(SEARCH_KEYWORD);
//         record("searchTip", "关键字=" + SEARCH_KEYWORD, tips != null,
//                 "返回 " + (tips == null ? "null" : tips.size() + " 条") + "；未登录时上游返回 empty_search，空结果属正常",
//                 start);

//         start = System.currentTimeMillis();
//         PlugSearchResult<PlugSearchMusicResult> songs = hander.querySongByName(searchKeyData());
//         List<PlugSearchMusicResult> records = songs == null ? null : songs.getRecords();
//         record("querySongByName", "关键字=" + SEARCH_KEYWORD, songs != null && records != null,
//                 "命中 " + (records == null ? "null" : records.size()) + " 条；未登录时为空但不应抛异常", start);
//         if (records != null) {
//             for (int i = 0; i < Math.min(3, records.size()); i++) {
//                 PlugSearchMusicResult item = records.get(i);
//                 log.info("    命中[{}] id={} name={} artist={} album={}",
//                         i + 1, item.getId(), item.getName(), item.getArtistName(), item.getAlbumName());
//             }
//         }

//         start = System.currentTimeMillis();
//         PlugSearchResult<PlugSearchArtistResult> artists = hander.queryArtistByName(searchKeyData());
//         record("queryArtistByName", "关键字=" + SEARCH_KEYWORD, artists != null && artists.getRecords() != null,
//                 "命中 " + (artists == null || artists.getRecords() == null ? "null" : artists.getRecords().size()) + " 条",
//                 start);

//         start = System.currentTimeMillis();
//         PlugSearchResult<PlugSearchAlbumResult> albums = hander.queryAlbumByName(searchKeyData());
//         record("queryAlbumByName", "关键字=" + SEARCH_KEYWORD, albums != null && albums.getRecords() != null,
//                 "命中 " + (albums == null || albums.getRecords() == null ? "null" : albums.getRecords().size()) + " 条",
//                 start);
//     }

//     // ==================================================================== 歌曲详情 / 歌词

//     private static void testSongDetail(QishuiHander hander) {
//         log.info("---------- 歌曲详情与歌词 ----------");

//         long start = System.currentTimeMillis();
//         Music music = hander.querySongById(TEST_TRACK_ID);
//         boolean ok = music != null
//                 && StringUtils.isNotBlank(music.getMusicName())
//                 && music.getMusicArtists() != null && !music.getMusicArtists().isEmpty()
//                 && StringUtils.isNotBlank(music.getMusicAlbum())
//                 && StringUtils.isNotBlank(music.getAlbumId());
//         record("querySongById(String)", "trackId=" + TEST_TRACK_ID, ok,
//                 music == null ? "返回 null" : describe(music), start);
//         if (music == null) {
//             return;
//         }

//         start = System.currentTimeMillis();
//         DownloadInfo byDownloadInfo = new DownloadInfo();
//         byDownloadInfo.setDownloadMusicId(TEST_TRACK_ID);
//         Music music2 = hander.querySongById(byDownloadInfo);
//         record("querySongById(DownloadInfo)", "trackId=" + TEST_TRACK_ID,
//                 music2 != null && StringUtils.isNotBlank(music2.getMusicName()),
//                 music2 == null ? "返回 null" : "name=" + music2.getMusicName(), start);

//         long startLyric = System.currentTimeMillis();
//         String lyric = hander.queryLyric(TEST_TRACK_ID);
//         boolean lyricOk = StringUtils.isNotBlank(lyric) && lyric.contains("[");
//         record("queryLyric", "trackId=" + TEST_TRACK_ID, lyricOk,
//                 lyric == null ? "返回 null" : "长度 " + lyric.length() + "（应为 LRC 时间轴格式）", startLyric);
//         if (lyricOk) {
//             String[] lines = lyric.split("\n");
//             for (int i = 0; i < Math.min(3, lines.length); i++) {
//                 log.info("    歌词[{}] {}", i, lines[i]);
//             }
//         }
//     }

//     // ==================================================================== 专辑 / 歌手

//     private static void testAlbumAndArtist(QishuiHander hander) {
//         log.info("---------- 专辑与歌手（分享页免登录） ----------");

//         long start = System.currentTimeMillis();
//         Album album = hander.queryAlbumById(TEST_ALBUM_ID);
//         int albumMusicCount = album == null || album.getMusics() == null ? 0 : album.getMusics().size();
//         boolean ok = album != null && StringUtils.isNotBlank(album.getAlbumName()) && albumMusicCount > 0;
//         record("queryAlbumById", "albumId=" + TEST_ALBUM_ID, ok,
//                 album == null ? "返回 null"
//                         : "name=" + album.getAlbumName() + "，artist=" + album.getAlbumArtist()
//                         + "，曲目数=" + albumMusicCount, start);

//         //兜底专辑 id（qishui_album_<trackId>）应能反查出真实专辑
//         start = System.currentTimeMillis();
//         Album fallbackAlbum = hander.queryAlbumById("qishui_album_" + TEST_TRACK_ID);
//         int fallbackCount = fallbackAlbum == null || fallbackAlbum.getMusics() == null
//                 ? 0 : fallbackAlbum.getMusics().size();
//         record("queryAlbumById(兜底id)", "qishui_album_" + TEST_TRACK_ID,
//                 fallbackAlbum != null && StringUtils.isNotBlank(fallbackAlbum.getAlbumName())
//                         && fallbackCount > 0,
//                 fallbackAlbum == null ? "返回 null"
//                         : "albumName=" + fallbackAlbum.getAlbumName()
//                         + "，albumId=" + fallbackAlbum.getAlbumId() + "，曲目数=" + fallbackCount, start);

//         start = System.currentTimeMillis();
//         List<Music> albumMusics = hander.getAlbumSongByAlbumsId(TEST_ALBUM_ID);
//         record("getAlbumSongByAlbumsId", "albumId=" + TEST_ALBUM_ID,
//                 albumMusics != null && !albumMusics.isEmpty(),
//                 "曲目数=" + (albumMusics == null ? "null" : albumMusics.size()), start);
//         if (albumMusics != null && !albumMusics.isEmpty()) {
//             Music first = albumMusics.get(0);
//             log.info("    专辑首曲：id={} name={} artist={}", first.getId(), first.getMusicName(), first.getMusicArtists());
//         }

//         start = System.currentTimeMillis();
//         Artists artist = hander.queryArtistById(TEST_ARTIST_ID);
//         boolean artistOk = artist != null
//                 && StringUtils.isNotBlank(artist.getId())
//                 && StringUtils.isNotBlank(artist.getMusicArtistsName());
//         record("queryArtistById", "artistId=" + TEST_ARTIST_ID, artistOk,
//                 artist == null ? "返回 null"
//                         : "name=" + artist.getMusicArtistsName() + "，头像="
//                         + (StringUtils.isBlank(artist.getMusicArtistsPhoto()) ? "空" : "有")
//                         + "，相册数=" + (artist.getAlbums() == null ? 0 : artist.getAlbums().size()), start);

//         start = System.currentTimeMillis();
//         List<Album> artistAlbums = hander.getAlbumsByArtist(TEST_ARTIST_ID);
//         record("getAlbumsByArtist", "artistId=" + TEST_ARTIST_ID,
//                 artistAlbums != null && !artistAlbums.isEmpty(),
//                 "专辑数=" + (artistAlbums == null ? "null" : artistAlbums.size()), start);
//         if (artistAlbums != null) {
//             for (int i = 0; i < Math.min(3, artistAlbums.size()); i++) {
//                 Album item = artistAlbums.get(i);
//                 log.info("    专辑[{}] id={} name={}", i + 1, item.getAlbumId(), item.getAlbumName());
//             }
//         }

//         //歌单：走 GET /luna/pc/playlist/detail 的 cursor 分页（参考 soda.py）
//         start = System.currentTimeMillis();
//         Album playlist = hander.queryAlbumById(TEST_PLAYLIST_ID);
//         int playlistTracks = playlist == null || playlist.getMusics() == null ? 0 : playlist.getMusics().size();
//         record("queryAlbumById(歌单)", "playlistId=" + TEST_PLAYLIST_ID, playlistTracks > 0,
//                 playlist == null ? "返回 null"
//                         : "歌单名=" + playlist.getAlbumName() + "，曲目数=" + playlistTracks + "（上游声明 59 首）", start);

//         start = System.currentTimeMillis();
//         List<Music> playlistMusics = hander.getAlbumSongByAlbumsId(TEST_PLAYLIST_ID);
//         record("getAlbumSongByAlbumsId(歌单)", "playlistId=" + TEST_PLAYLIST_ID,
//                 playlistMusics != null && !playlistMusics.isEmpty(),
//                 "曲目数=" + (playlistMusics == null ? "null" : playlistMusics.size()), start);
//     }

//     // ==================================================================== 下载

//     private static void testDownload(QishuiHander hander) {
//         log.info("---------- 下载接口 ----------");

//         Music music = hander.querySongById(TEST_TRACK_ID);
//         if (music == null) {
//             record("getDownloadUrl", "依赖歌曲详情", false, "歌曲详情为 null，跳过下载用例", System.currentTimeMillis());
//             return;
//         }

//         //单曲：m4a 最高档
//         stepDownloadUrl(hander, music, PlugBrType.QISHUI_M4A_320, "320kbps（m4a）");
//         //单曲：无损档（期望被修正为实际可用的 m4a 档位，不能出现假 flac）
//         stepDownloadUrl(hander, music, PlugBrType.QISHUI_FLAC_2000, "2000kbps（flac，期望自动降级）");

//         //专辑批量
//         long start = System.currentTimeMillis();
//         ArrayList<DownloadInfo> albumInfos = hander.downloadAlbum(TEST_ALBUM_ID, PlugBrType.QISHUI_M4A_320,
//                 null, false, null);
//         record("downloadAlbum", "albumId=" + TEST_ALBUM_ID,
//                 albumInfos != null && !albumInfos.isEmpty(),
//                 "生成下载任务 " + (albumInfos == null ? "null" : albumInfos.size()) + " 条", start);

//         //歌手批量（会遍历该歌手全部专辑，耗时较长）
//         start = System.currentTimeMillis();
//         List<DownloadInfo> artistInfos = hander.downloadArtistAllAlbum(TEST_ARTIST_ID, PlugBrType.QISHUI_M4A_320);
//         record("downloadArtistAllAlbum", "artistId=" + TEST_ARTIST_ID,
//                 artistInfos != null && !artistInfos.isEmpty(),
//                 "生成下载任务 " + (artistInfos == null ? "null" : artistInfos.size()) + " 条", start);

//         //歌单批量
//         start = System.currentTimeMillis();
//         ArrayList<DownloadInfo> playlistInfos = hander.downloadAlbum(TEST_PLAYLIST_ID,
//                 PlugBrType.QISHUI_M4A_320, null, false, null);
//         record("downloadAlbum(歌单)", "playlistId=" + TEST_PLAYLIST_ID,
//                 playlistInfos != null && !playlistInfos.isEmpty(),
//                 "生成下载任务 " + (playlistInfos == null ? "null" : playlistInfos.size()) + " 条", start);
//     }

//     /**
//      * 单曲下载地址 + 直链探测
//      */
//     private static void stepDownloadUrl(QishuiHander hander, Music music, PlugBrType brType, String scene) {
//         long start = System.currentTimeMillis();
//         String requestedId = brType.getId();
//         DownloadInfo downloadInfo = hander.musicToDownloadInfo(music, brType, false);
//         if (downloadInfo == null) {
//             record("getDownloadUrl", scene, false, "musicToDownloadInfo 返回 null", start);
//             return;
//         }
//         DownloadUrlResult result;
//         try {
//             result = hander.getDownloadUrl(downloadInfo);
//         } catch (Exception e) {
//             record("getDownloadUrl", scene, false, "异常：" + e.getMessage(), start);
//             return;
//         }
//         boolean hasUrl = result != null && StringUtils.isNotBlank(result.getUrl());
//         String note = result == null ? "返回 null"
//                 : "请求档位=" + requestedId + "，实际档位=" + result.getPlugBrTypeId()
//                 + "（bit=" + result.getBit() + "），落地档位=" + downloadInfo.getDownloadBrType()
//                 + "，errorMsg=" + (StringUtils.isBlank(result.getErrorMsg()) ? "无" : result.getErrorMsg());
//         record("getDownloadUrl", scene, hasUrl, note, start);
//         if (!hasUrl) {
//             return;
//         }
//         if (result.getOtherData() != null) {
//             log.info("    otherData={}", new LinkedHashMap<>(result.getOtherData()));
//         }
//         probeAudioUrl(hander.getConfig(), result.getUrl());
//     }

//     // ==================================================================== 登录

//     private static void testLogin(QishuiHander hander) {
//         log.info("---------- 登录相关 ----------");

//         long start = System.currentTimeMillis();
//         QishuiQr qr = hander.getQrImage();
//         boolean ok = qr != null
//                 && StringUtils.isNotBlank(qr.getToken())
//                 && StringUtils.isNotBlank(qr.getQrcode())
//                 && StringUtils.isNotBlank(qr.getCookie());
//         String note = qr == null ? "返回 null"
//                 : "token=" + shortText(qr.getToken()) + "，二维码长度=" + qr.getQrcode().length()
//                 + "，mime=" + qr.getMimeType() + "，有效期=" + qr.getExpireTime()
//                 + "，首包 Cookie 长度=" + qr.getCookie().length();
//         record("getQrImage", "扫码二维码获取", ok, note, start);

//         start = System.currentTimeMillis();
//         QishuiQrEventResult event = hander.checkQrCodeStatus();
//         QishuiQrStatus status = event == null ? null : event.getQrCodeLoginEvents();
//         record("checkQrCodeStatus", "刚获取二维码后轮询一次",
//                 status != null && status != QishuiQrStatus.STOP,
//                 "状态=" + (status == null ? "null" : status.getValue() + "（" + status.getDescribe() + "）")
//                         + "，原始 status=" + (event == null ? "null" : event.getStatus()), start);

//         start = System.currentTimeMillis();
//         Boolean loginStatus = hander.getLoginStatus();
//         record("getLoginStatus", "未登录环境", Boolean.FALSE.equals(loginStatus),
//                 "实际=" + loginStatus + "（未登录应为 false）", start);

//         start = System.currentTimeMillis();
//         QishuiSession session = hander.getUserInfo();
//         record("getUserInfo", "未登录环境", session == null,
//                 session == null ? "返回 null（符合预期）" : "返回用户：" + session.getNickname(), start);

//         start = System.currentTimeMillis();
//         List<JSONObject> playlists = hander.getUserPlaylists();
//         record("getUserPlaylists", "未登录环境", playlists != null,
//                 "返回 " + (playlists == null ? "null" : playlists.size()) + " 条（未登录为空列表）", start);

//         start = System.currentTimeMillis();
//         List<JSONObject> collection = hander.getMyCollectionMixed();
//         record("getMyCollectionMixed", "未登录环境", collection != null,
//                 "返回 " + (collection == null ? "null" : collection.size()) + " 条（未登录为空列表）", start);
//     }

//     // ==================================================================== 工具

//     /**
//      * 对直链发起 Range 请求，校验状态码与文件头魔数
//      */
//     private static void probeAudioUrl(QishuiConfig config, String url) {
//         long start = System.currentTimeMillis();
//         Response response = null;
//         try {
//             response = OkHttpUtils.builder()
//                     .url(url)
//                     .addHeader("Range", "bytes=0-1023")
//                     .addHeader("User-Agent", config.getUserAgent())
//                     .get()
//                     .syncReturnResponse();
//             if (response == null) {
//                 record("直链探测", "Range 请求", false, "请求失败（syncReturnResponse 返回 null）", start);
//                 return;
//             }
//             byte[] head = new byte[16];
//             int read = -1;
//             if (response.body() != null) {
//                 try (InputStream inputStream = response.body().byteStream()) {
//                     read = inputStream.read(head);
//                 }
//             }
//             String codec = read > 0 ? detectCodec(head, read) : "未知";
//             boolean ok = (response.code() == 200 || response.code() == 206) && read > 0
//                     && !"未知".equals(codec);
//             record("直链探测", "Range 请求", ok,
//                     "HTTP=" + response.code() + "，Content-Type=" + response.header("Content-Type")
//                             + "，编码=" + codec + "，文件头=" + toAscii(head, read), start);
//         } catch (Exception e) {
//             record("直链探测", "Range 请求", false, "异常：" + e.getMessage(), start);
//         } finally {
//             if (response != null) {
//                 response.close();
//             }
//         }
//     }

//     /**
//      * 文件头魔数识别音频编码
//      */
//     private static String detectCodec(byte[] head, int length) {
//         String ascii = toAscii(head, length);
//         if (ascii.startsWith("fLaC")) {
//             return "flac";
//         }
//         if (ascii.contains("ftyp")) {
//             return "m4a/mp4";
//         }
//         if (ascii.startsWith("ID3")) {
//             return "mp3";
//         }
//         return "未知";
//     }

//     private static String toAscii(byte[] data, int length) {
//         StringBuilder builder = new StringBuilder();
//         for (int i = 0; i < Math.min(length, data.length); i++) {
//             int value = data[i] & 0xFF;
//             builder.append(value >= 32 && value < 127 ? (char) value : '.');
//         }
//         return builder.toString();
//     }

//     /**
//      * 不启动 Spring，直接读 yml 绑定 {@link QishuiConfig}
//      */
//     private static QishuiConfig loadConfig() {
//         try {
//             ConfigurableEnvironment environment = new StandardEnvironment();
//             List<PropertySource<?>> sources = new YamlPropertySourceLoader()
//                     .load("application-qishui", new ClassPathResource("application-qishui.yml"));
//             for (PropertySource<?> source : sources) {
//                 environment.getPropertySources().addLast(source);
//             }
//             BindResult<QishuiConfig> bindResult = Binder.get(environment)
//                     .bind("qishui", Bindable.of(QishuiConfig.class));
//             if (!bindResult.isBound()) {
//                 log.error("未绑定到 qishui 配置");
//                 return null;
//             }
//             return bindResult.get();
//         } catch (Exception e) {
//             log.error("读取 application-qishui.yml 失败", e);
//             return null;
//         }
//     }

//     /**
//      * 手工构造 Hander 并注入配置与线程池（等价于 Spring 字段注入）
//      */
//     private static QishuiHander newQishuiHander(QishuiConfig config) {
//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);
//         ExecutorService executorService = Executors.newVirtualThreadPerTaskExecutor();
//         ReflectionTestUtils.setField(hander, "executorService", executorService);
//         return hander;
//     }

//     /**
//      * 造一份「未登录」的配置缓存（sessionid / cookie 为空）
//      */
//     private static void prepareUnloginConfigCache() {
//         Map<String, String> values = new LinkedHashMap<>();
//         values.put(SetConfigEnum.PLUG_QISHUI_OPEN.getKey(), "true");
//         values.put(SetConfigEnum.PLUG_QISHUI_SESSIONID.getKey(), "");
//         values.put(SetConfigEnum.PLUG_QISHUI_COOKIE.getKey(), "");
//         values.put(SetConfigEnum.PLUG_QISHUI_QRCODE.getKey(), "");
//         values.put(SetConfigEnum.PLUG_QISHUI_USER_INFO.getKey(), "");
//         values.put(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_MUSIC.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_PLAYLIST.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_TAG_SOURCE.getKey(), "");

//         HashMap<String, SqConfig> cache = new HashMap<>();
//         for (Map.Entry<String, String> entry : values.entrySet()) {
//             SqConfig sqConfig = new SqConfig();
//             sqConfig.setConfigKey(entry.getKey());
//             sqConfig.setConfigValue(entry.getValue());
//             cache.put(entry.getKey(), sqConfig);
//         }
//         SqConfigCache.setSqConfigMap(cache);
//         log.info("已构造未登录配置缓存，共 {} 项", cache.size());
//     }

//     private static SearchKeyData searchKeyData() {
//         return new SearchKeyData()
//                 .setSearchkey(SEARCH_KEYWORD)
//                 .setPlugName("qishui")
//                 .setPageIndex(1)
//                 .setPageSize(10);
//     }

//     private static String describe(Music music) {
//         return "name=" + music.getMusicName()
//                 + "，歌手=" + music.getMusicArtists()
//                 + "，专辑=" + music.getMusicAlbum()
//                 + "（albumId=" + music.getAlbumId() + "）"
//                 + "，时长(ms)=" + music.getMusicDuration()
//                 + "，格式=" + music.getMusicFormat()
//                 + "，bit=" + music.getBit()
//                 + "，档位=" + music.getBits();
//     }

//     private static String shortText(String text) {
//         if (StringUtils.isBlank(text)) {
//             return "空";
//         }
//         return text.length() <= 16 ? text : text.substring(0, 16) + "...";
//     }

//     /**
//      * 记录一条自测结果
//      *
//      * @param api   接口名
//      * @param scene 测试场景
//      * @param ok    是否正常
//      * @param note  备注
//      * @param start 开始时间（毫秒）
//      */
//     private static void record(String api, String scene, boolean ok, String note, long start) {
//         long cost = System.currentTimeMillis() - start;
//         RESULT_ROWS.add(new String[]{api, scene, ok ? "正常" : "异常", note + "（耗时 " + cost + "ms）"});
//         if (ok) {
//             log.info("  [通过] {} / {}：{}（{}ms）", api, scene, note, cost);
//         } else {
//             log.warn("  [失败] {} / {}：{}（{}ms）", api, scene, note, cost);
//         }
//     }

//     private static void printSummary() {
//         long pass = RESULT_ROWS.stream().filter(row -> "正常".equals(row[2])).count();
//         long fail = RESULT_ROWS.size() - pass;
//         StringBuilder builder = new StringBuilder();
//         builder.append("\n| 接口名称 | 测试场景 | 是否正常 | 问题备注 |\n");
//         builder.append("| --- | --- | --- | --- |\n");
//         for (String[] row : RESULT_ROWS) {
//             builder.append("| ").append(row[0])
//                     .append(" | ").append(row[1])
//                     .append(" | ").append(row[2])
//                     .append(" | ").append(row[3].replace("|", "/"))
//                     .append(" |\n");
//         }
//         log.info(builder.toString());
//         log.info("==================== 自测结束：通过 {} 项，失败 {} 项 ====================", pass, fail);
//     }
// }
