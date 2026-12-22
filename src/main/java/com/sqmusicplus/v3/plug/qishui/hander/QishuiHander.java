//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.hander;

// import com.alibaba.fastjson2.JSON;
// import com.alibaba.fastjson2.JSONArray;
// import com.alibaba.fastjson2.JSONObject;
// import com.alibaba.fastjson2.filter.SimplePropertyPreFilter;
// import com.sqmusicplus.v3.base.entity.DownloadInfo;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.PlugBrType;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
// import com.sqmusicplus.v3.plug.base.hander.SearchHanderAbstract;
// import com.sqmusicplus.v3.plug.base.hander.SearchHander;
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
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiVipInfo;
// import com.sqmusicplus.v3.plug.qishui.enums.QishuiDownloadMode;
// import com.sqmusicplus.v3.plug.qishui.enums.QishuiQrStatus;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiAppLoginClient;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiAudioDecryptor;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiCommerceApi;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiLyricParser;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiMediaV2Client;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiSpadeDecryptor;
// import com.sqmusicplus.v3.utils.StringUtils;
// import com.sqmusicplus.v3.utils.DownloadUtils;
// import com.sqmusicplus.v3.utils.FfmpegLocator;
// import com.sqmusicplus.v3.utils.SafeFileUtil;
// import lombok.Data;
// import lombok.extern.slf4j.Slf4j;
// import org.springframework.beans.factory.annotation.Autowired;
// import org.springframework.beans.factory.annotation.Qualifier;
// import org.springframework.stereotype.Service;

// import java.io.File;
// import java.nio.charset.StandardCharsets;
// import java.time.Instant;
// import java.time.LocalDate;
// import java.time.ZoneId;
// import java.util.ArrayList;
// import java.util.Collections;
// import java.util.Comparator;
// import java.util.HashMap;
// import java.util.HashSet;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.Set;
// import java.util.concurrent.Callable;
// import java.util.concurrent.ExecutionException;
// import java.util.concurrent.ExecutorService;
// import java.util.concurrent.Future;
// import java.util.concurrent.TimeUnit;
// import java.util.regex.Matcher;
// import java.util.regex.Pattern;

// /**
//  * @Classname QishuiHander
//  * @Description 汽水音乐（Qishui / 抖音音乐 LunaPC）处理器
//  * <p>
//  * 基础 URL 与固定鉴权参数全部来自 application-qishui.yml（{@link QishuiConfig}）；
//  * 所有网络请求统一走 {@link QishuiRequestUtil}（内部使用 OkHttpUtils）；
//  * 二维码生成与轮询参考 QQHander + qishui-api；加密参数参考 musicdl。
//  * </p>
//  * <p>
//  * 数据来源说明（均已实测）：
//  * <ol>
//  *     <li>歌曲详情 / 歌词：GET /luna/h5/seo_track（免登录可用，同时返回 track_player）</li>
//  *     <li>专辑 / 歌手 / 歌单详情：分享页 _ROUTER_DATA（免登录可用）</li>
//  *     <li>搜索：/luna/pc/search/**（需登录态；未登录时上游返回 empty_search）</li>
//  *     <li>VIP 音源：POST /luna/pc/track_v2 → track_player.url_player_info（需登录态）</li>
//  * </ol>
//  * </p>
//  * <p>
//  * 依赖声明：本类只访问 {@code api.qishui.com} 与 {@code music.douyin.com} 两个官方域名，
//  * <b>不接入任何第三方解析服务</b>（如 qiuyu520 / qqovo 之类的外部站点）。
//  * 登录态优先取完整音源，未登录时使用官方免费播放档；两者都取不到时如实返回错误，
//  * 不做任何伪造或外部兜底。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// @Slf4j
// @Service("qishuiHander")
// public class QishuiHander extends SearchHanderAbstract {

//     /**
//      * 插件名称（与 PlugBrType.plugName 保持一致）
//      */
//     private static final String PLUG_NAME = "qishui";

//     /**
//      * 汽水音乐支持的音质档位（不可变常量，避免每次搜索重复创建）
//      */
//     private static final List<PlugBrType> QISHUI_BR_TYPES = List.of(
//             PlugBrType.QISHUI_M4A_128,
//             PlugBrType.QISHUI_M4A_192,
//             PlugBrType.QISHUI_M4A_320,
//             PlugBrType.QISHUI_FLAC_2000,
//             PlugBrType.QISHUI_MP3_320);

//     /**
//      * 汽水搜索服务端固定每页 20 条（count 参数会被忽略），分页只能用 cursor 偏移
//      */
//     private static final int SEARCH_PAGE_SIZE = 20;

//     /**
//      * 歌单分页翻页上限（防止上游分页异常导致死循环）
//      */
//     private static final int MAX_PLAYLIST_PAGE = 50;

//     /**
//      * 兜底专辑 id 前缀（曲目没有专辑 id 时使用，解析时可反查回曲目）
//      */
//     private static final String FALLBACK_ALBUM_PREFIX = "qishui_album_";

//     /**
//      * 纯数字 id
//      */
//     private static final Pattern NUMERIC_ID_PATTERN = Pattern.compile("^\\d+$");

//     /**
//      * URL / 文本中的数字 id
//      */
//     private static final Pattern LONG_NUMBER_PATTERN = Pattern.compile("(\\d{6,})");

//     /**
//      * 从 URL 中提取指定参数的 id
//      */
//     private static final Pattern TRACK_ID_PARAM = Pattern.compile("[?&]track_id=(\\d+)");
//     private static final Pattern ALBUM_ID_PARAM = Pattern.compile("[?&]album_id=(\\d+)");
//     private static final Pattern PLAYLIST_ID_PARAM = Pattern.compile("[?&]playlist_id=(\\d+)");
//     private static final Pattern ARTIST_ID_PARAM = Pattern.compile("[?&]artist_id=(\\d+)");
//     private static final Pattern PATH_TRACK_ID = Pattern.compile("/(?:track|song)/(\\d+)");

//     /**
//      * 资源 id 参数正则集合（分享链接解析用）
//      */
//     private static final List<Pattern> RESOURCE_ID_PARAMS = List.of(
//             TRACK_ID_PARAM, ALBUM_ID_PARAM, PLAYLIST_ID_PARAM, ARTIST_ID_PARAM);

//     /**
//      * vod 直链里的码率参数（br=126，单位 kbps）
//      */
//     private static final Pattern URL_BR_PARAM = Pattern.compile("[?&]br=(\\d+)");

//     /**
//      * 汽水 quality 档位排序（越小越低）
//      */
//     private static final Map<String, Integer> QUALITY_RANK = Map.of(
//             "medium", 1,
//             "higher", 2,
//             "highest", 3,
//             "lossless", 4,
//             "hi_res", 5,
//             "hires", 5);

//     @Autowired
//     private QishuiConfig config;

//     @Autowired
//     @Qualifier("qishuiQrthreadPoolTaskExecutor")
//     private ExecutorService executorService;

//     /**
//      * 二维码检查线程
//      */
//     private Future<QishuiQrEventResult> qrCodeCheckFuture;

//     /**
//      * 取码后是否自动异步监听扫码状态（默认 true）
//      * <p>调用方自己轮询时必须关闭，避免双路轮询触发上游限流。</p>
//      */
//     private boolean autoCheckQrStatus = true;

//     // ==================================================================== SearchHander 基础

//     @Override
//     public QishuiConfig getConfig() {
//         return config;
//     }

//     @Override
//     public String getPlugName() {
//         return PLUG_NAME;
//     }

//     @Override
//     public List<String> searchTip(String searchKey) {
//         List<String> tips = new ArrayList<>();
//         if (StringUtils.isBlank(searchKey)) {
//             return tips;
//         }
//         try {
//             JSONObject json = searchTrack(searchKey, 1);
//             if (json == null) {
//                 json = searchMixed(searchKey, 1);
//             }
//             for (JSONObject track : extractTracks(json)) {
//                 String name = trackName(track);
//                 if (StringUtils.isBlank(name)) {
//                     continue;
//                 }
//                 List<String> artists = QishuiRequestUtil.artistNames(track.getJSONArray("artists"));
//                 tips.add(artists.isEmpty() ? name : name + " " + String.join(",", artists));
//                 if (tips.size() >= 10) {
//                     break;
//                 }
//             }
//         } catch (Exception e) {
//             log.error("汽水音乐搜索提示异常", e);
//         }
//         return tips;
//     }

//     @Override
//     public PlugSearchResult<PlugSearchMusicResult> querySongByName(SearchKeyData searchKeyData) {
//         PlugSearchResult<PlugSearchMusicResult> result = new PlugSearchResult<>();
//         List<PlugSearchMusicResult> records = new ArrayList<>();
//         int pageIndex = resolvePageIndex(searchKeyData);
//         result.setRecords(records);
//         result.setSearchIndex(pageIndex);
//         result.setSearchSize(SEARCH_PAGE_SIZE);
//         result.setSearchTotal(0);
//         result.setPlugName(PLUG_NAME);
//         if (searchKeyData == null || StringUtils.isBlank(searchKeyData.getSearchkey())) {
//             result.setSearchKeyWork("");
//             return result;
//         }
//         String keyword = searchKeyData.getSearchkey().trim();
//         result.setSearchKeyWork(keyword);
//         JSONObject json = searchTrack(keyword, pageIndex);
//         if (json == null || extractTracks(json).isEmpty()) {
//             //单曲搜索接口不可用时退化为聚合搜索（登录态下两者均可用）
//             json = searchMixed(keyword, pageIndex);
//         }
//         if (json != null) {
//             for (JSONObject track : extractTracks(json)) {
//                 PlugSearchMusicResult item = trackToSearchMusic(track);
//                 if (item != null) {
//                     records.add(item);
//                 }
//             }
//             result.setSearchTotal(resolveTotal(json, records.size()));
//         }
//         logSearchResult("单曲", keyword, records.size());
//         return result;
//     }

//     @Override
//     public PlugSearchResult<PlugSearchArtistResult> queryArtistByName(SearchKeyData searchKeyData) {
//         PlugSearchResult<PlugSearchArtistResult> result = new PlugSearchResult<>();
//         List<PlugSearchArtistResult> records = new ArrayList<>();
//         int pageIndex = resolvePageIndex(searchKeyData);
//         result.setRecords(records);
//         result.setSearchIndex(pageIndex);
//         result.setSearchSize(SEARCH_PAGE_SIZE);
//         result.setSearchTotal(0);
//         result.setPlugName(PLUG_NAME);
//         if (searchKeyData == null || StringUtils.isBlank(searchKeyData.getSearchkey())) {
//             result.setSearchKeyWork("");
//             return result;
//         }
//         String keyword = searchKeyData.getSearchkey().trim();
//         result.setSearchKeyWork(keyword);
//         JSONObject json = searchArtist(keyword, pageIndex);
//         List<JSONObject> artistNodes = extractEntities(json, "artist");
//         if (artistNodes.isEmpty()) {
//             //歌手接口不可用时退化为聚合搜索的歌手分组
//             json = searchMixed(keyword, pageIndex);
//             artistNodes = extractEntities(json, "artist");
//         }
//         if (artistNodes.isEmpty()) {
//             //再退化为从单曲结果中提取歌手
//             artistNodes = collectArtistsFromTracks(searchTrackForFallback(keyword, pageIndex));
//         }
//         Set<String> added = new HashSet<>();
//         for (JSONObject artist : artistNodes) {
//             String id = artistId(artist);
//             String name = artistName(artist);
//             if (StringUtils.isBlank(id) && StringUtils.isBlank(name)) {
//                 continue;
//             }
//             if (StringUtils.isNotBlank(id) && !added.add(id)) {
//                 continue;
//             }
//             PlugSearchArtistResult item = new PlugSearchArtistResult();
//             item.setArtistid(id);
//             item.setArtistName(StringUtils.isBlank(name) ? "未知歌手" : name);
//             item.setPic(QishuiRequestUtil.parseArtistAvatar(artist));
//             item.setPlugName(PLUG_NAME);
//             item.setTotal("1");
//             item.setDataInfo(artist);
//             records.add(item);
//         }
//         result.setSearchTotal(records.size());
//         logSearchResult("歌手", keyword, records.size());
//         return result;
//     }

//     @Override
//     public PlugSearchResult<PlugSearchAlbumResult> queryAlbumByName(SearchKeyData searchKeyData) {
//         PlugSearchResult<PlugSearchAlbumResult> result = new PlugSearchResult<>();
//         List<PlugSearchAlbumResult> records = new ArrayList<>();
//         int pageIndex = resolvePageIndex(searchKeyData);
//         result.setRecords(records);
//         result.setSearchIndex(pageIndex);
//         result.setSearchSize(SEARCH_PAGE_SIZE);
//         result.setSearchTotal(0);
//         result.setPlugName(PLUG_NAME);
//         if (searchKeyData == null || StringUtils.isBlank(searchKeyData.getSearchkey())) {
//             result.setSearchKeyWork("");
//             return result;
//         }
//         String keyword = searchKeyData.getSearchkey().trim();
//         result.setSearchKeyWork(keyword);
//         JSONObject json = searchAlbum(keyword, pageIndex);
//         List<JSONObject> albumNodes = extractEntities(json, "album");
//         if (albumNodes.isEmpty()) {
//             //汽水的专辑在聚合搜索中以 playlist 结构返回
//             json = searchMixed(keyword, pageIndex);
//             albumNodes = extractEntities(json, "album");
//             if (albumNodes.isEmpty()) {
//                 albumNodes = extractEntities(json, "playlist");
//             }
//         }
//         if (albumNodes.isEmpty()) {
//             json = searchPlaylists(keyword, pageIndex);
//             albumNodes = extractEntities(json, "playlist", "album");
//         }
//         if (albumNodes.isEmpty()) {
//             albumNodes = collectAlbumsFromTracks(searchTrackForFallback(keyword, pageIndex));
//         }
//         Set<String> added = new HashSet<>();
//         for (JSONObject node : albumNodes) {
//             PlugSearchAlbumResult item = nodeToSearchAlbum(node);
//             if (item == null) {
//                 continue;
//             }
//             if (StringUtils.isNotBlank(item.getAlbumid()) && !added.add(item.getAlbumid())) {
//                 continue;
//             }
//             records.add(item);
//         }
//         result.setSearchTotal(records.size());
//         logSearchResult("专辑", keyword, records.size());
//         return result;
//     }

//     /**
//      * 按歌曲 id 查询歌曲信息
//      * <p>
//      * 下游（SearchHanderAbstract.dnonloadAndSaveToFile）对返回值有非空约束：
//      * musicName / musicAlbum / musicArtists / artistsIds / albumId 必须可用，
//      * 且 queryAlbumById 不允许返回 null，这里统一做兜底。
//      * </p>
//      */
//     @Override
//     public Music querySongById(String SongId) {
//         String trackId = normalizeTrackId(SongId);
//         if (StringUtils.isBlank(trackId)) {
//             log.warn("汽水音乐歌曲id为空或无法解析：{}", SongId);
//             return null;
//         }
//         //优先免登录可用的 H5 SEO 接口（同时返回曲目与歌词）
//         Music music = h5ToMusic(getH5SeoTrack(trackId), trackId);
//         if (music != null) {
//             return music;
//         }
//         //兜底一：分享页（SEO 页面结构变化时的备用数据源）
//         music = shareTrackToMusic(trackId);
//         if (music != null) {
//             return music;
//         }
//         //兜底二：PC track_v2（需登录态）
//         JSONObject track = unwrapTrackV2(getTrackDetail(trackId));
//         if (track != null) {
//             return trackToMusic(track, trackId);
//         }
//         log.warn("汽水音乐未查询到歌曲详情，trackId={}", trackId);
//         return null;
//     }

//     @Override
//     public Music querySongById(DownloadInfo downloadInfo) {
//         if (downloadInfo == null) {
//             return null;
//         }
//         return querySongById(downloadInfo.getDownloadMusicId());
//     }

//     @Override
//     public Artists queryArtistById(String artistId) {
//         String id = normalizeNumericId(artistId);
//         Artists artists = new Artists();
//         artists.setId(StringUtils.isBlank(id) ? artistId : id);
//         artists.setMusicArtistsName("未知歌手");
//         artists.setMusicArtistsPhoto("");
//         artists.setAlbums(new ArrayList<>());
//         artists.setDataInfo(new JSONObject());
//         if (StringUtils.isBlank(id)) {
//             return artists;
//         }
//         //免登录：歌手分享页（包含简介、头像、专辑列表）
//         JSONObject page = shareArtistPage(id);
//         if (page != null) {
//             JSONObject info = page.getJSONObject("artistInfo");
//             if (info != null) {
//                 artists.setId(QishuiRequestUtil.firstNonBlank(QishuiRequestUtil.getString(info, "id"), id));
//                 String name = QishuiRequestUtil.firstNonBlank(
//                         info.getString("name"), info.getString("simple_display_name"));
//                 if (StringUtils.isNotBlank(name)) {
//                     artists.setMusicArtistsName(name);
//                 }
//                 artists.setMusicArtistsPhoto(QishuiRequestUtil.parseArtistAvatar(info));
//                 JSONObject profile = info.getJSONObject("artist_profile");
//                 if (profile != null) {
//                     artists.setMusicArtistsDescribe(QishuiRequestUtil.firstNonBlank(
//                             profile.getString("intro"), profile.getString("description")));
//                     artists.setMusicArtistsAlias(QishuiRequestUtil.firstNonBlank(
//                             profile.getString("name_translation"), profile.getString("full_display_name")));
//                 }
//                 artists.setDataInfo(info);
//                 artists.setAlbums(albumListToAlbums(page.getJSONArray("albumList"), name));
//                 return artists;
//             }
//         }
//         //兜底：聚合搜索匹配
//         JSONObject matched = findArtistNode(id);
//         if (matched != null) {
//             String name = artistName(matched);
//             if (StringUtils.isNotBlank(name)) {
//                 artists.setMusicArtistsName(name);
//             }
//             artists.setMusicArtistsPhoto(QishuiRequestUtil.parseArtistAvatar(matched));
//             artists.setDataInfo(matched);
//         }
//         return artists;
//     }

//     /**
//      * 查询专辑信息
//      * <p>
//      * 注意：下游（SearchHanderAbstract）会直接使用返回值，且不会判空，因此本方法永不返回 null。
//      * </p>
//      */
//     @Override
//     public Album queryAlbumById(String albumId) {
//         Album fallback = emptyAlbum(albumId);
//         if (StringUtils.isBlank(albumId)) {
//             return fallback;
//         }
//         //兜底专辑 id（qishui_album_<trackId>）必须先判前缀：
//         //否则 normalizeNumericId 会把前缀剥成纯数字，反查分支永远走不到
//         if (albumId.startsWith(FALLBACK_ALBUM_PREFIX)) {
//             String trackId = albumId.substring(FALLBACK_ALBUM_PREFIX.length());
//             Album byTrack = albumByTrackId(trackId.trim());
//             return byTrack == null ? fallback : byTrack;
//         }
//         String id = normalizeNumericId(albumId);
//         if (StringUtils.isBlank(id)) {
//             return fallback;
//         }
//         //免登录：专辑分享页（包含专辑信息与全部曲目）
//         Album album = shareAlbumToAlbum(id);
//         if (album != null && album.getMusics() != null && !album.getMusics().isEmpty()) {
//             return album;
//         }
//         //兼容歌单 id：/luna/playlist/detail
//         Album playlistAlbum = playlistToAlbum(id);
//         if (playlistAlbum != null && playlistAlbum.getMusics() != null && !playlistAlbum.getMusics().isEmpty()) {
//             return playlistAlbum;
//         }
//         return album == null ? fallback : album;
//     }

//     @Override
//     public String queryLyric(String SongId) {
//         String trackId = normalizeTrackId(SongId);
//         if (StringUtils.isBlank(trackId)) {
//             return "";
//         }
//         // h5 track_v2 直接带回 lyric.content（KRC 逐字），优先用它；旧 SEO 接口作兜底
//         JSONObject h5 = getTrackDetail(trackId);
//         if (h5 == null) {
//             h5 = getH5SeoTrack(trackId);
//         }
//         if (h5 == null) {
//             return shareTrackLyric(trackId);
//         }
//         JSONObject lyric = h5.getJSONObject("lyric");
//         if (lyric == null) {
//             return "";
//         }
//         String content = QishuiRequestUtil.firstNonBlank(lyric.getString("content"), lyric.getString("lyric"));
//         return QishuiLyricParser.toLrc(content);
//     }

//     @Override
//     public List<Album> getAlbumsByArtist(String artistId) {
//         List<Album> albums = new ArrayList<>();
//         String id = normalizeNumericId(artistId);
//         if (StringUtils.isBlank(id)) {
//             return albums;
//         }
//         JSONObject page = shareArtistPage(id);
//         if (page == null) {
//             log.warn("汽水音乐未获取到歌手专辑，artistId={}", id);
//             return albums;
//         }
//         JSONObject info = page.getJSONObject("artistInfo");
//         String artistName = info == null ? "" : QishuiRequestUtil.firstNonBlank(
//                 info.getString("name"), info.getString("simple_display_name"));
//         albums.addAll(albumListToAlbums(page.getJSONArray("albumList"), artistName));
//         return albums;
//     }

//     @Override
//     public List<Music> getAlbumSongByAlbumsId(String albumsId) {
//         if (StringUtils.isBlank(albumsId)) {
//             return new ArrayList<>();
//         }
//         Album album = queryAlbumById(albumsId);
//         List<Music> musics = album.getMusics();
//         return musics == null ? new ArrayList<>() : musics;
//     }

//     // ==================================================================== 下载地址

//     /**
//      * 获取下载地址
//      * <p>
//      * 双通道：
//      * <ol>
//      *     <li>登录态：POST /luna/pc/track_v2 → track_player.url_player_info → Result.Data.PlayInfoList，
//      *         取完整音源，otherData 携带 playAuth / hexKey / encrypted=true</li>
//      *     <li>免登录：GET /luna/h5/seo_track → track_player.url_player_info → PlayInfoList，
//      *         免费曲目可拿到整曲（实测最高 m4a ~260kbps），VIP 曲目则只给试听片段，
//      *         由 previewStart/previewEnd 判定后标记 otherData.audition</li>
//      * </ol>
//      * 两条通道都是官方接口，不接第三方解析服务；全部失败时直接返回错误信息。
//      * 解密工具见 {@link com.sqmusicplus.v3.plug.qishui.util.QishuiAudioDecryptor}，本方法不负责落盘解密。
//      * </p>
//      */
//     @Override
//     public DownloadUrlResult getDownloadUrl(DownloadInfo downloadInfo) {
//         if (downloadInfo == null) {
//             return null;
//         }
//         String brTypeId = downloadInfo.getDownloadBrType();
//         PlugBrType requested = PlugBrType.findById(brTypeId);
//         String trackId = normalizeTrackId(downloadInfo.getDownloadMusicId());
//         if (StringUtils.isBlank(trackId)) {
//             return errorResult(brTypeId, "汽水音乐下载失败：歌曲id为空");
//         }

//         QishuiDownloadMode mode = config.downloadMode();
//         log.debug("汽水音乐取链模式={}，trackId={}", mode.getValue(), trackId);
//         switch (mode) {
//             case ANDROID:
//                 return getDownloadUrlAndroid(downloadInfo, trackId, brTypeId, requested);
//             case PC:
//                 return getDownloadUrlPc(downloadInfo, trackId, brTypeId, requested);
//             case AUTO:
//             default:
//                 return getDownloadUrlAuto(downloadInfo, trackId, brTypeId, requested);
//         }
//     }

//     /**
//      * 自动模式（历史行为）：登录态 / App 完整曲库优先，失败回落 PC/Web 免费音源。
//      */
//     private DownloadUrlResult getDownloadUrlAuto(DownloadInfo downloadInfo, String trackId,
//                                                  String brTypeId, PlugBrType requested) {
//         boolean canUseFullCatalog = QishuiRequestUtil.hasLogin() || QishuiMediaV2Client.hasAppSessionid(config);
//         if (canUseFullCatalog) {
//             DownloadUrlResult vip = buildVipDownloadUrl(trackId, brTypeId, requested);
//             if (vip != null && StringUtils.isNotBlank(vip.getUrl())) {
//                 applyEffectiveBrType(downloadInfo, vip, brTypeId);
//                 log.info("汽水音乐[auto]使用登录态音源，trackId={}，quality={}", trackId,
//                         vip.getOtherData() == null ? "" : vip.getOtherData().get("quality"));
//                 return vip;
//             }
//         }
//         return getDownloadUrlPc(downloadInfo, trackId, brTypeId, requested);
//     }

//     /**
//      * Android App 通道：强制走 App 完整曲库（media_v2 + X-Gorgon，纯 Java 取链）。
//      * <p>
//      * 若没有 App sessionid，无法拿到完整音源，如实返回配置提示，
//      * 不静默回落到 PC/Web（否则用户以为切到了安卓通道实际却在用 Web 试听）。
//      * </p>
//      */
//     private DownloadUrlResult getDownloadUrlAndroid(DownloadInfo downloadInfo, String trackId,
//                                                     String brTypeId, PlugBrType requested) {
//         if (!QishuiMediaV2Client.hasAppSessionid(config)) {
//             log.warn("汽水音乐[android]通道不可用：未配置 App sessionid，trackId={}", trackId);
//             return errorResult(brTypeId,
//                     "安卓通道需要 App 端 sessionid，请先通过短信登录获取（或先通过短信登录配置 App 端登录态）");
//         }
//         DownloadUrlResult vip = buildVipDownloadUrl(trackId, brTypeId, requested);
//         if (vip != null && StringUtils.isNotBlank(vip.getUrl())) {
//             applyEffectiveBrType(downloadInfo, vip, brTypeId);
//             log.info("汽水音乐[android]使用 App 完整音源，trackId={}，quality={}", trackId,
//                     vip.getOtherData() == null ? "" : vip.getOtherData().get("quality"));
//             return vip;
//         }
//         //App 通道本身失败：如实报错，告知可切到 pc 模式取免费曲
//         return errorResult(brTypeId, "安卓通道未取到音源（App sessionid 可能已失效，请重新短信登录或配置自动续期）");
//     }

//     /**
//      * PC 客户端通道：与 Android 共用同一套纯 Java media_v2 完整链路。
//      * <p>
//      * 关键事实（2026-12-16 实测）：PC 客户端取链接口与安卓是同一个 {@code /luna/media_v2}，
//      * 缓存里的 video_model 结构完全一致（video_list / spade_a / kid / dy_q 签名）。差别只在
//      * 客户端用 native 动态签名头 + PC 扫码 sessionid（该 sessionid 已被服务端拒 1000006），
//      * 而我们用纯 Java X-Gorgon + Android App sessionid（短信登录，纯请求）即可拿到同一完整档位，
//      * 含 lossless FLAC。因此 PC 模式和 android 模式共用内核，客户端完全无需打开。
//      * </p>
//      * 有 App sessionid 时走 media_v2 完整链路（免费曲 + VIP 无损）；仅当未配置 App sessionid
//      * 时才回落 H5 免费音源（纯 Web Cookie，无 App 登录态时的兜底）。
//      */
//     private DownloadUrlResult getDownloadUrlPc(DownloadInfo downloadInfo, String trackId,
//                                                String brTypeId, PlugBrType requested) {
//         if (QishuiMediaV2Client.hasAppSessionid(config)) {
//             DownloadUrlResult vip = buildVipDownloadUrl(trackId, brTypeId, requested);
//             if (vip != null && StringUtils.isNotBlank(vip.getUrl())) {
//                 applyEffectiveBrType(downloadInfo, vip, brTypeId);
//                 log.info("汽水音乐[pc]使用 media_v2 完整音源（与安卓同内核），trackId={}，quality={}", trackId,
//                         vip.getOtherData() == null ? "" : vip.getOtherData().get("quality"));
//                 return vip;
//             }
//         }
//         // 无 App sessionid 时的兜底：H5 Web Cookie 免费曲
//         DownloadUrlResult normal = buildH5DownloadUrl(trackId, brTypeId, requested);
//         if (normal != null && StringUtils.isNotBlank(normal.getUrl())) {
//             applyEffectiveBrType(downloadInfo, normal, brTypeId);
//             log.info("汽水音乐[pc]使用 Web 兜底音源，trackId={}，quality={}，audition={}", trackId,
//                     normal.getOtherData() == null ? "" : normal.getOtherData().get("quality"),
//                     normal.getOtherData() == null ? "" : normal.getOtherData().get("audition"));
//             return normal;
//         }
//         return errorResult(brTypeId, "PC 通道未获取到音源：请配置 App sessionid（短信登录）以走 media_v2 完整链路");
//     }

//     /**
//      * 用实际音源的编码修正 {@link DownloadInfo} 的档位
//      * <p>
//      * 关键：下载落地时文件扩展名取自 {@code downloadInfo.getDownloadBrType()} 对应的
//      * {@link PlugBrType#getType()}，因此当实际音源与请求档位编码不一致时
//      * （例如请求无损但只拿到 m4a），必须回写档位，否则会生成「假 flac」文件。
//      * </p>
//      */
//     private PlugBrType applyEffectiveBrType(DownloadInfo downloadInfo, DownloadUrlResult result, String requestedId) {
//         PlugBrType effective = PlugBrType.findById(requestedId);
//         if (result.getOtherData() != null) {
//             String effectiveId = result.getOtherData().get("effectiveBrTypeId");
//             if (StringUtils.isNotBlank(effectiveId)) {
//                 PlugBrType byId = PlugBrType.findById(effectiveId);
//                 if (byId != null) {
//                     effective = byId;
//                 }
//             }
//         }
//         if (effective == null) {
//             return null;
//         }
//         String originalId = downloadInfo.getDownloadBrType();
//         if (!effective.getId().equals(originalId)) {
//             log.warn("汽水音乐实际音源编码与请求档位不一致，已自动修正档位：{} -> {}（避免文件扩展名与内容不符）",
//                     originalId, effective.getId());
//             downloadInfo.setDownloadBrType(effective.getId());
//         }
//         result.setPlugBrTypeId(effective.getId());
//         result.setBit(String.valueOf(effective.getBit()));
//         return effective;
//     }

//     /**
//      * 登录态完整音源通道（VIP 加密音源）
//      * <p>
//      * 先走 H5 详情（{@code /luna/h5/track_v2}，GET + device_platform=web）：免费曲直接给整曲；
//      * VIP 专享曲只给试听片段（{@code audition=true}）。此时用配置的 App 端 sessionid
//      * 走纯 Java media_v2 取完整 {@code video_model}，取出完整档位（含 lossless / highest）
//      * 的 main_url + spade_a 作为加密音源返回。
//      * </p>
//      */
//     private DownloadUrlResult buildVipDownloadUrl(String trackId, String brTypeId, PlugBrType requested) {
//         // 配了 App 端 sessionid 时，纯 Java media_v2 是官方 App 的完整音源接口：免费曲与 VIP 曲统一优先。
//         // 免费曲若上游提供 lossless，media_v2 也能直接拿到无损 FLAC（H5 通道只有约 260kbps 的明文 m4a）。
//         if (QishuiMediaV2Client.hasAppSessionid(config)) {
//             DownloadUrlResult offline = buildOfflineMediaV2DownloadUrl(trackId, brTypeId, requested);
//             if (offline != null && StringUtils.isNotBlank(offline.getUrl())) {
//                 return offline;
//             }
//         }
//         // h5 track_v2 是 GET + device_platform=web 的通道，一次就带回 track_player.video_model
//         JSONObject trackJson = getTrackDetail(trackId);
//         DownloadUrlResult h5 = null;
//         if (trackJson != null && trackJson.getJSONObject("track") != null) {
//             h5 = buildUrlByPlayerInfo(trackJson, trackId, brTypeId, requested, false);
//         } else {
//             log.debug("汽水音乐 H5 曲目详情不可用，trackId={}", trackId);
//         }
//         // H5 对 VIP 专享曲只给试听片段（audition=true）→ 纯 Java media_v2 兜底（短信登录的 App sessionid）
//         boolean audition = h5 == null || (h5.getOtherData() != null
//                 && "true".equalsIgnoreCase(h5.getOtherData().get("audition")));
//         if (audition) {
//             DownloadUrlResult offline = buildOfflineMediaV2DownloadUrl(trackId, brTypeId, requested);
//             if (offline != null && StringUtils.isNotBlank(offline.getUrl())) {
//                 return offline;
//             }
//         }
//         return h5;
//     }

//     /**
//      * 纯 Java 脱机 media_v2 取链（VIP 整曲 / 无损首选通道）
//      * <p>
//      * 用 {@link QishuiMediaV2Client} 以纯 Java 复刻的 {@code X-Gorgon} 签名直接
//      * {@code POST /luna/media_v2}，只要配置了 Android App 端 sessionid
//      * （{@code qishui.appSessionid}，Web sessionid 不通用）即可拿到完整
//      * {@code video_model}（含 lossless / highest 档 main_url + spade_a），全程无手机 / Frida 依赖。
//      * </p>
//      */
//     private DownloadUrlResult buildOfflineMediaV2DownloadUrl(String trackId, String brTypeId, PlugBrType requested) {
//         JSONObject capture = QishuiMediaV2Client.captureTrack(config, trackId);
//         if (capture == null) {
//             log.debug("汽水音乐纯 Java media_v2 脱机取链不可用（请确认已通过短信登录获取 App sessionid），trackId={}", trackId);
//             return null;
//         }
//         return buildCaptureDownloadResult(capture, trackId, brTypeId, requested, "media_v2_offline");
//     }

//     /**
//      * 将 media_v2 拿到的 video_model 载体统一组装为下载结果
//      */
//     private DownloadUrlResult buildCaptureDownloadResult(JSONObject capture, String trackId, String brTypeId,
//                                                          PlugBrType requested, String source) {
//         JSONObject stream = QishuiMediaV2Client.pickStream(capture, requested);
//         if (stream == null) {
//             log.warn("汽水音乐取链结果无可用档位（source={}），trackId={}", source, trackId);
//             return null;
//         }
//         String url = stream.getString("main_url");
//         String quality = QishuiRequestUtil.firstNonBlank(stream.getString("quality"), "");
//         long rawBitrate = stream.getLongValue("bitrate");
//         long bitrate = toKbps(rawBitrate);
//         long size = stream.getLongValue("size");
//         String vtype = QishuiRequestUtil.firstNonBlank(stream.getString("vtype"), "");
//         String spadeA = stream.getString("spade_a");
//         String kid = QishuiRequestUtil.firstNonBlank(stream.getString("kid"), "");
//         boolean encrypted = stream.getBooleanValue("encrypt");
//         boolean lossless = isLosslessAudio(vtype, quality, rawBitrate);
//         boolean mp3Request = requested != null && "mp3".equalsIgnoreCase(requested.getType());
//         //320 MP3 为本地转码档位：保留请求档位（落盘扩展名 .mp3），实际音源格式另记 sourceFormat
//         PlugBrType effective = mp3Request ? requested
//                 : resolveEffectiveBrType(requested, lossless, bitrate, quality);
//         long videoDurationMs = (long) (capture.getDoubleValue("videoDurationSec") * 1000);

//         DownloadUrlResult result = new DownloadUrlResult();
//         result.setUrl(url);
//         result.setPlugBrTypeId(effective == null ? brTypeId : effective.getId());
//         result.setBit(effective == null ? "" : String.valueOf(effective.getBit()));
//         HashMap<String, String> otherData = new HashMap<>(14);
//         otherData.put("source", source);
//         boolean hasKey = encrypted && StringUtils.isNotBlank(spadeA);
//         otherData.put("encrypted", String.valueOf(hasKey));
//         if (StringUtils.isNotBlank(spadeA)) {
//             //下载端统一认 playAuth 字段
//             otherData.put("playAuth", spadeA);
//             otherData.put("spade_a", spadeA);
//             String hexKey = QishuiSpadeDecryptor.extractKey(spadeA);
//             if (StringUtils.isNotBlank(hexKey)) {
//                 otherData.put("hexKey", hexKey);
//             }
//         }
//         otherData.put("kid", kid);
//         otherData.put("format", mp3Request ? "mp3" : (lossless ? "flac" : vtype));
//         otherData.put("sourceFormat", lossless ? "flac" : vtype);
//         if (mp3Request) {
//             otherData.put("transcode", "mp3_320");
//         }
//         otherData.put("bitrate", String.valueOf(bitrate));
//         otherData.put("size", String.valueOf(size));
//         otherData.put("quality", quality);
//         otherData.put("audition", "false");
//         otherData.put("requestBrTypeId", brTypeId);
//         otherData.put("effectiveBrTypeId", effective == null ? brTypeId : effective.getId());
//         if (videoDurationMs > 0) {
//             otherData.put("itemDurationMs", String.valueOf(videoDurationMs));
//             otherData.put("trackDurationMs", String.valueOf(videoDurationMs));
//         }
//         result.setOtherData(otherData);
//         log.info("汽水音乐整曲取链完成（source={}）：trackId={} quality={} bitrate={}kbps size={}KB encrypted={} 输出格式={} 时长={}s",
//                 source, trackId, quality, bitrate, size / 1024, otherData.get("encrypted"),
//                 otherData.get("format"), videoDurationMs / 1000);
//         return result;
//     }

//     /**
//      * 免登录通道（H5 SEO 曲目详情）
//      * <p>
//      * 先走 {@code track_player.url_player_info}（vod 签名，可能为空），
//      * 为空时退回分享页 {@code audioWithLyricsOption.url}——
//      * 该直链实测可拿完整曲目（free 曲目为整曲，VIP 曲目为试听片段）。
//      * </p>
//      */
//     private DownloadUrlResult buildH5DownloadUrl(String trackId, String brTypeId, PlugBrType requested) {
//         // h5 track_v2：详情 + 播放地址 + 完整歌词一次拿全（device_platform=web 放行）
//         JSONObject h5 = getTrackDetail(trackId);
//         if (h5 != null) {
//             long trackDuration = trackDurationMs(h5);
//             DownloadUrlResult byPlayer = buildUrlByPlayerInfo(h5, trackId, brTypeId, requested, true, trackDuration);
//             if (byPlayer != null) {
//                 return byPlayer;
//             }
//         }
//         return buildShareAudioDownloadUrl(trackId, brTypeId, requested);
//     }

//     /**
//      * 分享页音源通道（免登录兜底）
//      * <p>
//      * 分享页 {@code loaderData.track_page.audioWithLyricsOption} 内联了一条 vod 直链，
//      * 免登录即可播放；收益是「H5 SEO 没给 url_player_info 时也不至于无链接可用」。
//      * 直链 query 里的 {@code br} 即真实码率（kbps），据此校正档位，
//      * 再用 {@code previewStart/previewEnd} 与 {@code duration} 判断是否为试听片段。
//      * </p>
//      */
//     private DownloadUrlResult buildShareAudioDownloadUrl(String trackId, String brTypeId, PlugBrType requested) {
//         JSONObject page = shareTrackPage(trackId);
//         if (page == null) {
//             return null;
//         }
//         JSONObject audio = firstJson(page, "audioWithLyricsOption", "audio_with_lyrics_option");
//         if (audio == null) {
//             return null;
//         }
//         String url = QishuiRequestUtil.firstNonBlank(audio.getString("url"), audio.getString("playUrl"));
//         if (StringUtils.isBlank(url)) {
//             return null;
//         }
//         long bitrate = parseUrlBr(url);
//         long durationMs = (long) (audio.getDoubleValue("duration") * 1000);
//         long previewStart = audio.getLongValue("previewStart", 0L);
//         long previewEnd = audio.getLongValue("previewEnd", 0L);
//         boolean encrypted = audio.getBooleanValue("encrypt");

//         PlugBrType effective;
//         if (bitrate > 0) {
//             effective = PlugBrType.findByPlugNameAndBit(PLUG_NAME, bitFromBitrateValue(bitrate));
//         } else {
//             effective = requested;
//         }
//         if (effective == null) {
//             effective = PlugBrType.QISHUI_M4A_128;
//         }
//         //previewEnd 明显短于整曲时长 → 试听片段（实测 free 曲目 previewEnd 等于 duration）
//         boolean audition = previewEnd > 0 && durationMs > 0 && previewEnd < durationMs - 3L;

//         HashMap<String, String> otherData = new HashMap<>(10);
//         otherData.put("source", "share_page");
//         otherData.put("encrypted", String.valueOf(encrypted));
//         otherData.put("format", effective.getType());
//         otherData.put("bitrate", String.valueOf(bitrate));
//         otherData.put("quality", "");
//         otherData.put("requestBrTypeId", brTypeId);
//         otherData.put("effectiveBrTypeId", effective.getId());
//         otherData.put("audition", String.valueOf(audition));
//         if (audition) {
//             otherData.put("auditionDurationMs", String.valueOf((previewEnd - previewStart) * 1000));
//             log.warn("汽水音乐分享页音源为试听片段（{} 秒 / 全曲 {} 秒），完整歌曲需登录后走 VIP 加密音源",
//                     previewEnd - previewStart, durationMs / 1000);
//         }

//         DownloadUrlResult result = new DownloadUrlResult();
//         result.setUrl(url);
//         result.setPlugBrTypeId(effective.getId());
//         result.setBit(String.valueOf(effective.getBit()));
//         result.setOtherData(otherData);
//         return result;
//     }

//     /**
//      * 从 vod 直链的 query 里取 br（kbps）
//      */
//     private long parseUrlBr(String url) {
//         if (StringUtils.isBlank(url)) {
//             return 0L;
//         }
//         Matcher matcher = URL_BR_PARAM.matcher(url);
//         if (!matcher.find()) {
//             return 0L;
//         }
//         try {
//             return Long.parseLong(matcher.group(1));
//         } catch (NumberFormatException e) {
//             return 0L;
//         }
//     }

//     /**
//      * 解析 track_player.url_player_info → PlayInfoList → 可用音源
//      */
//     private DownloadUrlResult buildUrlByPlayerInfo(JSONObject json, String trackId, String brTypeId,
//                                                    PlugBrType requested, boolean auditionChannel) {
//         return buildUrlByPlayerInfo(json, trackId, brTypeId, requested, auditionChannel, 0L);
//     }

//     /**
//      * 解析 track_player.url_player_info → PlayInfoList → 可用音源
//      *
//      * @param json            含 track_player 的响应
//      * @param trackId         曲目 id
//      * @param brTypeId        请求的档位 id
//      * @param requested       请求的档位
//      * @param auditionChannel 历史参数，仅为保持调用签名；试听判定已改为统一按「音源时长 vs 整曲时长」，不再区分通道
//      * @param trackDuration   曲目总时长（毫秒），用于识别试听片段
//      */
//     private DownloadUrlResult buildUrlByPlayerInfo(JSONObject json, String trackId, String brTypeId,
//                                                    PlugBrType requested, boolean auditionChannel,
//                                                    long trackDuration) {
//         JSONObject trackPlayer = firstJson(json, "track_player", "trackPlayer");
//         if (trackPlayer == null) {
//             return null;
//         }
//         String urlPlayerInfo = QishuiRequestUtil.firstNonBlank(
//                 trackPlayer.getString("url_player_info"), trackPlayer.getString("urlPlayerInfo"));
//         if (StringUtils.isBlank(urlPlayerInfo)) {
//             return null;
//         }
//         //url_player_info 是完整地址，直接请求，不再拼接 pcApi
//         JSONObject infoJson = QishuiRequestUtil.getAbsolute(config, urlPlayerInfo, null);
//         JSONObject data = unwrapUrlPlayerData(infoJson);
//         JSONArray playInfoList = data == null ? null : data.getJSONArray("PlayInfoList");
//         if (playInfoList == null || playInfoList.isEmpty()) {
//             return null;
//         }
//         JSONObject best = pickPlayInfo(playInfoList, requested);
//         if (best == null) {
//             return null;
//         }
//         String url = QishuiRequestUtil.firstNonBlank(
//                 best.getString("MainPlayUrl"), best.getString("BackupPlayUrl"),
//                 best.getString("mainPlayUrl"), best.getString("backupPlayUrl"));
//         if (StringUtils.isBlank(url)) {
//             return null;
//         }

//         String format = QishuiRequestUtil.firstNonBlank(
//                 best.getString("Format"), best.getString("format"));
//         long bitrate = toKbps(best.getLongValue("Bitrate", best.getLongValue("bitrate", 0L)));
//         long size = best.getLongValue("Size", best.getLongValue("size", 0L));
//         String quality = QishuiRequestUtil.firstNonBlank(
//                 best.getString("Quality"), best.getString("quality"));
//         String playAuth = QishuiRequestUtil.firstNonBlank(
//                 best.getString("PlayAuth"), best.getString("playAuth"));
//         String spadeA = QishuiRequestUtil.firstNonBlank(
//                 best.getString("SpadeA"), best.getString("spade_a"), best.getString("spadeA"));
//         //PlayAuth 与 spade_a 都可能是密钥载体（实测两者等值或只给其中一个），任一存在即视为加密
//         String decryptKey = QishuiRequestUtil.firstNonBlank(playAuth, spadeA);
//         String hexKey = QishuiSpadeDecryptor.extractKey(decryptKey);

//         boolean lossless = isLosslessAudio(format, quality, bitrate);
//         PlugBrType effective = resolveEffectiveBrType(requested, lossless, bitrate, quality);

//         DownloadUrlResult result = new DownloadUrlResult();
//         result.setUrl(url);
//         result.setPlugBrTypeId(effective == null ? brTypeId : effective.getId());
//         result.setBit(effective == null ? "" : String.valueOf(effective.getBit()));
//         HashMap<String, String> otherData = new HashMap<>(12);
//         otherData.put("source", "web_h5");
//         otherData.put("encrypted", String.valueOf(StringUtils.isNotBlank(decryptKey)));
//         if (StringUtils.isNotBlank(decryptKey)) {
//             //统一以 playAuth 键名往下传，下载端只认这一个字段
//             otherData.put("playAuth", decryptKey);
//         }
//         if (StringUtils.isNotBlank(spadeA) && !spadeA.equals(decryptKey)) {
//             otherData.put("spade_a", spadeA);
//         }
//         if (StringUtils.isNotBlank(hexKey)) {
//             otherData.put("hexKey", hexKey);
//         }
//         otherData.put("format", format);
//         otherData.put("bitrate", String.valueOf(bitrate));
//         otherData.put("size", String.valueOf(size));
//         otherData.put("quality", quality);
//         otherData.put("requestBrTypeId", brTypeId);
//         otherData.put("effectiveBrTypeId", effective == null ? brTypeId : effective.getId());

//         //试听标记：VIP 专享曲目<b>无论是否登录</b>都只给片段（实测《流沙》整曲 242 秒只给 30 秒），
//         //因此判定不能限定在免登录通道，必须用「音源时长 vs 曲目总时长」统一判断
//         long totalDurationMs = trackDuration > 0 ? trackDuration : trackDurationMs(json);
//         long itemDurationMs = (long) (best.getDoubleValue("Duration") * 1000);
//         boolean audition = totalDurationMs > 0 && itemDurationMs > 0
//                 && itemDurationMs + 3000 < totalDurationMs;
//         otherData.put("audition", String.valueOf(audition));
//         if (itemDurationMs > 0) {
//             otherData.put("itemDurationMs", String.valueOf(itemDurationMs));
//         }
//         if (totalDurationMs > 0) {
//             otherData.put("trackDurationMs", String.valueOf(totalDurationMs));
//         }
//         if (audition) {
//             otherData.put("auditionDurationMs", String.valueOf(itemDurationMs));
//             log.warn("汽水音乐只能取到试听片段：音源 {} 秒 / 整曲 {} 秒（该曲目为 VIP 专享，完整音频需会员）",
//                     itemDurationMs / 1000, totalDurationMs / 1000);
//         }
//         result.setOtherData(otherData);
//         return result;
//     }

//     /**
//      * 从 PlayInfoList 中挑选最接近请求档位的音源
//      * <p>
//      * 优先完全匹配 quality；其次同编码族里档位最接近的；最后退回码率最高的可用项。
//      * </p>
//      */
//     private JSONObject pickPlayInfo(JSONArray playInfoList, PlugBrType requested) {
//         List<JSONObject> candidates = new ArrayList<>();
//         for (int i = 0; i < playInfoList.size(); i++) {
//             JSONObject item = playInfoList.getJSONObject(i);
//             if (item == null) {
//                 continue;
//             }
//             String url = QishuiRequestUtil.firstNonBlank(
//                     item.getString("MainPlayUrl"), item.getString("BackupPlayUrl"),
//                     item.getString("mainPlayUrl"), item.getString("backupPlayUrl"));
//             if (StringUtils.isNotBlank(url)) {
//                 candidates.add(item);
//             }
//         }
//         if (candidates.isEmpty()) {
//             return null;
//         }
//         if (requested == null) {
//             candidates.sort((a, b) -> Integer.compare(qualityRank(b), qualityRank(a)));
//             return candidates.get(0);
//         }
//         String wantType = requested.getType();
//         int wantRank = requestRank(requested);
//         JSONObject best = null;
//         long bestScore = Long.MAX_VALUE;
//         for (JSONObject item : candidates) {
//             int rank = qualityRank(item);
//             boolean sameCodec = wantType.equalsIgnoreCase(codecType(item));
//             //评分：编码不符惩罚 100，档位差距按 10 倍计
//             long score = (sameCodec ? 0 : 100) + Math.abs(rank - wantRank) * 10L;
//             if (score < bestScore) {
//                 bestScore = score;
//                 best = item;
//             }
//         }
//         return best;
//     }

//     /**
//      * 音源 quality 档位序号
//      */
//     private int qualityRank(JSONObject item) {
//         if (item == null) {
//             return 0;
//         }
//         String quality = QishuiRequestUtil.firstNonBlank(
//                 item.getString("Quality"), item.getString("quality")).toLowerCase();
//         Integer rank = QUALITY_RANK.get(quality);
//         if (rank != null) {
//             return rank;
//         }
//         //quality 缺失时按格式与码率兜底
//         if (isLosslessAudio(item.getString("Format"), "lossless", item.getLongValue("Bitrate", 0L))) {
//             return 4;
//         }
//         long kbps = toKbps(item.getLongValue("Bitrate", item.getLongValue("bitrate", 0L)));
//         return bitFromBitrate(kbps);
//     }

//     /**
//      * 请求档位对应的档位序号（1~4）
//      */
//     private int requestRank(PlugBrType requested) {
//         if (requested == null) {
//             return 2;
//         }
//         if ("flac".equalsIgnoreCase(requested.getType())) {
//             return 4;
//         }
//         return bitFromBitrate(requested.getBit() == null ? 0L : requested.getBit());
//     }

//     /**
//      * 音源编码类型（m4a / flac）
//      */
//     private String codecType(JSONObject item) {
//         String format = QishuiRequestUtil.firstNonBlank(
//                 item.getString("Format"), item.getString("format")).toLowerCase();
//         if (format.contains("flac") || format.contains("alac") || format.contains("wav")) {
//             return "flac";
//         }
//         return "m4a";
//     }

//     /**
//      * 按音源真实编码解析最终生效的音质档位
//      *
//      * @param requested 请求的档位，可为 null
//      * @param lossless  音源是否无损
//      * @param bitrate   音源码率（kbps）
//      * @param quality   汽水返回的 quality
//      */
//     /**
//      * 按「实际音源」修正档位
//      * <p>
//      * <b>不能直接把请求档位当成实际档位</b>：非 VIP 账号请求 320 时上游只会给
//      * higher（约 130kbps）甚至 medium，如果原样返回 {@code qishui_m4a_320}，
//      * 上层就会按 320 的扩展名/码率记档，得到「假 320」。
//      * 因此统一以实际音源的 quality / 码率反推档位。
//      * </p>
//      */
//     private PlugBrType resolveEffectiveBrType(PlugBrType requested, boolean lossless, long bitrate, String quality) {
//         String expectedType = lossless ? "flac" : "m4a";
//         //实际档位：优先按上游 quality 声明反推，缺失时再按码率
//         PlugBrType actual = tierByQuality(quality);
//         if (actual == null || !expectedType.equalsIgnoreCase(actual.getType())) {
//             Integer bit = lossless ? PlugBrType.QISHUI_FLAC_2000.getBit() : bitFromBitrateValue(bitrate);
//             actual = PlugBrType.findByPlugNameAndBit(PLUG_NAME, bit);
//         }
//         if (actual == null) {
//             actual = lossless ? PlugBrType.QISHUI_FLAC_2000 : PlugBrType.QISHUI_M4A_128;
//         }
//         //请求档位与实际完全一致时才沿用请求档位，否则一律以实际为准
//         if (requested != null && expectedType.equalsIgnoreCase(requested.getType())
//                 && requested.getId().equals(actual.getId())) {
//             return requested;
//         }
//         return actual;
//     }

//     /**
//      * 构造失败结果（带上错误信息，便于上层日志展示）
//      */
//     private DownloadUrlResult errorResult(String brTypeId, String errorMsg) {
//         DownloadUrlResult result = new DownloadUrlResult();
//         result.setPlugBrTypeId(brTypeId);
//         result.setErrorMsg(errorMsg);
//         log.warn(errorMsg);
//         return result;
//     }

//     // ==================================================================== 下载落盘（含加密音源解密）

//     /**
//      * 下载并落盘
//      * <p>
//      * 汽水有两条音源：
//      * <ul>
//      *     <li>免登录 / 免费档：明文 m4a，直接走基类的「拿链接 → 下载 → 写标签」流程；</li>
//      *     <li>登录态 VIP 档：vod 直链是 spade 加密的 mp4（stsd=enca、senc 记录逐样本 IV、mdat 密文），
//      *         必须先按 {@code PlayAuth} 解出 AES-128 密钥，再逐样本 AES-CTR 解密，
//      *         否则落盘得到的是一个播放器打不开的密文文件。</li>
//      * </ul>
//      * 因此这里只对「加密音源」接管下载，其余情况原样交给基类，避免把已经稳定的流程改坏。
//      * </p>
//      */
//     @Override
//     public void dnonloadAndSaveToFile(DownloadInfo downloadInfo, SearchHander searchHander) {
//         if (downloadInfo == null) {
//             return;
//         }
//         String musicName = downloadInfo.getDownloadMusicname();
//         boolean mp3Request = isMp3Requested(downloadInfo);
//         //加密音源只会出现在登录态 / App 端会话通道；两者皆无且不是 MP3 转码请求时直接走基类，省掉一次多余的详情请求
//         if (!QishuiRequestUtil.hasLogin() && !QishuiMediaV2Client.hasAppSessionid(config) && !mp3Request) {
//             super.dnonloadAndSaveToFile(downloadInfo, searchHander);
//             return;
//         }
//         DownloadUrlResult result;
//         try {
//             result = getDownloadUrl(downloadInfo);
//         } catch (Exception e) {
//             log.warn("汽水音乐下载前获取音源异常，交由基类流程处理：{} - {}", musicName, e.getMessage());
//             super.dnonloadAndSaveToFile(downloadInfo, searchHander);
//             return;
//         }
//         if (!isEncryptedResult(result)) {
//             if (mp3Request) {
//                 downloadPlainAndTranscode(downloadInfo, searchHander, result);
//                 return;
//             }
//             super.dnonloadAndSaveToFile(downloadInfo, searchHander);
//             return;
//         }
//         downloadEncrypted(downloadInfo, searchHander, result);
//     }

//     /**
//      * 请求档位是否为 MP3（本地转码档位）
//      */
//     private boolean isMp3Requested(DownloadInfo downloadInfo) {
//         if (downloadInfo == null) {
//             return false;
//         }
//         PlugBrType br = PlugBrType.findById(downloadInfo.getDownloadBrType());
//         return br != null && "mp3".equalsIgnoreCase(br.getType());
//     }

//     /**
//      * 明文音源（H5 免费 m4a）→ 本地 ffmpeg 转码 320kbps MP3 → 落盘
//      */
//     private void downloadPlainAndTranscode(DownloadInfo downloadInfo, SearchHander searchHander,
//                                            DownloadUrlResult result) {
//         String musicName = downloadInfo.getDownloadMusicname();
//         File tempFile = null;
//         try {
//             DownloadTarget target = prepareDownloadTarget(downloadInfo, searchHander);
//             File targetFile = target.getFile();
//             String skipWhenExists = SqConfigCache.getSqConfigValue(SetConfigEnum.SYSTEM_FILE_EXIST_NOT_DOWNLOAD);
//             if (Boolean.parseBoolean(skipWhenExists) && targetFile.exists() && targetFile.length() > 0) {
//                 log.info("汽水音乐：{} 文件已存在，跳过下载：{}", musicName, targetFile.getAbsolutePath());
//                 return;
//             }
//             log.info("汽水音乐：{} 命中明文音源（quality={}），下载后本地转码 320kbps MP3",
//                     musicName, result.getOtherData() == null ? "" : result.getOtherData().get("quality"));
//             tempFile = File.createTempFile("qishui_plain_", ".bin", DownloadUtils.getProgramTempDir());
//             if (!DownloadUtils.download(result.getUrl(), tempFile)) {
//                 throw new RuntimeException("明文音源下载失败（网络异常）");
//             }
//             if (!isAudioPayload(tempFile)) {
//                 throw new RuntimeException("下载内容不是有效音频（可能链接已过期或被风控）");
//             }
//             if (!transcodeToMp3(tempFile, targetFile)) {
//                 throw new RuntimeException("MP3 320kbps 转码失败（请确认 ffmpeg 可用：-Dffmpeg.path 或 FFMPEG_PATH）");
//             }
//             downloadInfo.setDownloadBrType(PlugBrType.QISHUI_MP3_320.getId());
//             target.setFile(targetFile);
//             afterAudioSaved(target, downloadInfo, searchHander, targetFile);
//         } catch (Exception e) {
//             log.error("汽水音乐明文音源转码 MP3 失败：{} - {}，trackId={}", musicName, e.getMessage(),
//                     downloadInfo.getDownloadMusicId(), e);
//             throw new RuntimeException(musicName + " 下载失败：" + e.getMessage(), e);
//         } finally {
//             if (tempFile != null && tempFile.exists()) {
//                 SafeFileUtil.safeDelete(tempFile);
//             }
//         }
//     }

//     /**
//      * 用 ffmpeg 把无损/最高档音源转成 320kbps CBR MP3（libmp3lame）
//      * <p>汽水官方 media_v2 / H5 只下发 AAC(m4a) 与 FLAC 码流，没有 MP3 档；
//      * 320 MP3 由无损 FLAC（优先）或最高档 AAC 在本地转码得到。</p>
//      */
//     private boolean transcodeToMp3(File source, File target) {
//         if (source == null || !source.isFile() || source.length() == 0) {
//             return false;
//         }
//         String ffmpeg = FfmpegLocator.ffmpegPath();
//         if (StringUtils.isBlank(ffmpeg)) {
//             log.error("汽水音乐 MP3 转码失败：找不到 ffmpeg（可用 -Dffmpeg.path 或 FFMPEG_PATH 指定）");
//             return false;
//         }
//         File parent = target.getParentFile();
//         if (parent != null && !parent.exists() && !parent.mkdirs()) {
//             log.error("汽水音乐 MP3 转码失败：无法创建目录 {}", parent.getAbsolutePath());
//             return false;
//         }
//         List<String> cmd = new ArrayList<>();
//         cmd.add(ffmpeg);
//         cmd.add("-y");
//         cmd.add("-v");
//         cmd.add("error");
//         cmd.add("-i");
//         cmd.add(source.getAbsolutePath());
//         cmd.add("-map");
//         cmd.add("0:a:0");
//         cmd.add("-vn");
//         cmd.add("-c:a");
//         cmd.add("libmp3lame");
//         cmd.add("-b:a");
//         cmd.add("320k");
//         cmd.add("-id3v2_version");
//         cmd.add("3");
//         cmd.add(target.getAbsolutePath());
//         Process process = null;
//         try {
//             process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
//             String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
//             if (!process.waitFor(300, TimeUnit.SECONDS)) {
//                 process.destroyForcibly();
//                 log.error("汽水音乐 MP3 转码超时：{}", source.getName());
//                 SafeFileUtil.safeDelete(target);
//                 return false;
//             }
//             int exit = process.exitValue();
//             if (exit != 0 || !target.isFile() || target.length() == 0) {
//                 log.error("汽水音乐 MP3 转码失败：ffmpeg exit={}，输出={}，日志={}",
//                         exit, target.getAbsolutePath(), output);
//                 SafeFileUtil.safeDelete(target);
//                 return false;
//             }
//             log.info("汽水音乐 MP3 转码完成：{} -> {}（{}KB，320kbps）",
//                     source.getName(), target.getName(), target.length() / 1024);
//             return true;
//         } catch (Exception e) {
//             if (process != null) {
//                 process.destroyForcibly();
//             }
//             log.error("汽水音乐 MP3 转码异常：{}", e.getMessage(), e);
//             SafeFileUtil.safeDelete(target);
//             return false;
//         }
//     }

//     /**
//      * 加密音源：下载到临时文件 → 解密 → 落盘 → 写标签/封面/歌词
//      */
//     private void downloadEncrypted(DownloadInfo downloadInfo, SearchHander searchHander, DownloadUrlResult result) {
//         String musicName = downloadInfo.getDownloadMusicname();
//         String playAuth = result.getOtherData().get("playAuth");
//         File tempFile = null;
//         try {
//             DownloadTarget target = prepareDownloadTarget(downloadInfo, searchHander);
//             File targetFile = target.getFile();
//             String skipWhenExists = SqConfigCache.getSqConfigValue(SetConfigEnum.SYSTEM_FILE_EXIST_NOT_DOWNLOAD);
//             if (Boolean.parseBoolean(skipWhenExists) && targetFile.exists() && targetFile.length() > 0) {
//                 log.info("汽水音乐：{} 文件已存在，跳过下载：{}", musicName, targetFile.getAbsolutePath());
//                 return;
//             }
//             log.info("汽水音乐：{} 命中加密音源（quality={}，bitrate={}kbps），开始下载密文",
//                     musicName, result.getOtherData().get("quality"), result.getOtherData().get("bitrate"));

//             tempFile = File.createTempFile("qishui_enc_", ".bin", DownloadUtils.getProgramTempDir());
//             if (!DownloadUtils.download(result.getUrl(), tempFile)) {
//                 throw new RuntimeException("加密音源下载失败（网络异常）");
//             }
//             if (!isAudioPayload(tempFile)) {
//                 throw new RuntimeException("下载内容不是有效音频（可能链接已过期或被风控）");
//             }

//             boolean mp3Request = isMp3Requested(downloadInfo);
//             //MP3 为本地转码档位：解密产物先落到临时路径（裸 flac/m4a），再转码成最终 .mp3
//             File decodeTarget = mp3Request
//                     ? new File(DownloadUtils.getProgramTempDir(), "qishui_dec_" + System.nanoTime() + ".bin")
//                     : targetFile;
//             QishuiAudioDecryptor.DecryptResult decryptResult =
//                     QishuiAudioDecryptor.decryptFile(tempFile.getAbsolutePath(), playAuth,
//                             decodeTarget.getAbsolutePath());
//             if (decryptResult == null || !decryptResult.isSuccess()) {
//                 String errorMsg = decryptResult == null ? "未知错误" : decryptResult.getErrorMsg();
//                 //上游偶尔给「带 PlayAuth 但容器本身没有 senc」的明文，这种情况按明文落盘即可
//                 if (isPlainContainer(errorMsg)) {
//                     log.warn("汽水音乐：{} 标注加密但容器内无 senc box（实为明文），按明文处理", musicName);
//                     if (mp3Request) {
//                         if (!transcodeToMp3(tempFile, targetFile)) {
//                             throw new RuntimeException("MP3 320kbps 转码失败（请确认 ffmpeg 可用：-Dffmpeg.path 或 FFMPEG_PATH）");
//                         }
//                         downloadInfo.setDownloadBrType(PlugBrType.QISHUI_MP3_320.getId());
//                         target.setFile(targetFile);
//                         afterAudioSaved(target, downloadInfo, searchHander, targetFile);
//                         return;
//                     }
//                     DownloadUtils.moveToTarget(tempFile, targetFile);
//                     target.setFile(targetFile);
//                     afterAudioSaved(target, downloadInfo, searchHander, targetFile);
//                     return;
//                 }
//                 throw new RuntimeException("音频解密失败：" + errorMsg);
//             }
//             File audioFile = new File(decryptResult.getOutputPath());
//             log.info("汽水音乐：{} 解密完成，编码={}，样本数={}，输出={}",
//                     musicName, decryptResult.getCodec(), decryptResult.getSampleCount(), audioFile.getName());

//             if (mp3Request) {
//                 try {
//                     if (!transcodeToMp3(audioFile, targetFile)) {
//                         throw new RuntimeException("MP3 320kbps 转码失败（源=" + audioFile.getName()
//                                 + "，请确认 ffmpeg 可用：-Dffmpeg.path 或 FFMPEG_PATH）");
//                     }
//                 } finally {
//                     SafeFileUtil.safeDelete(audioFile);
//                 }
//                 downloadInfo.setDownloadBrType(PlugBrType.QISHUI_MP3_320.getId());
//                 target.setFile(targetFile);
//                 log.info("汽水音乐：{} 已由 {} 转码为 MP3 320kbps：{}", musicName, audioFile.getName(), targetFile.getName());
//                 afterAudioSaved(target, downloadInfo, searchHander, targetFile);
//                 return;
//             }

//             //实际编码可能与请求档位不一致（例如请求 flac 但音源是 m4a），回写档位名避免扩展名与内容不符
//             correctBrTypeAfterDecrypt(downloadInfo, result, decryptResult);
//             target.setFile(audioFile);
//             afterAudioSaved(target, downloadInfo, searchHander, audioFile);
//         } catch (Exception e) {
//             log.error("汽水音乐加密音源下载失败：{} - {}，trackId={}", musicName, e.getMessage(),
//                     downloadInfo.getDownloadMusicId(), e);
//             throw new RuntimeException(musicName + " 下载失败：" + e.getMessage(), e);
//         } finally {
//             if (tempFile != null && tempFile.exists()) {
//                 SafeFileUtil.safeDelete(tempFile);
//             }
//         }
//     }

//     /**
//      * 判断解密失败原因是否为「容器本身没加密」
//      *
//      * @param errorMsg 解密器返回的失败原因
//      */
//     private boolean isPlainContainer(String errorMsg) {
//         if (StringUtils.isBlank(errorMsg)) {
//             return false;
//         }
//         return errorMsg.contains("senc") || errorMsg.contains("未加密");
//     }

//     /**
//      * 判断音源是否加密（需要解密才能播放）
//      */
//     private boolean isEncryptedResult(DownloadUrlResult result) {
//         if (result == null || result.getOtherData() == null) {
//             return false;
//         }
//         String playAuth = result.getOtherData().get("playAuth");
//         return StringUtils.isNotBlank(playAuth)
//                 && Boolean.parseBoolean(result.getOtherData().get("encrypted"));
//     }

//     /**
//      * 解密后按真实编码回写下载档位
//      * <p>基类落盘文件名取自 {@code downloadBrType} 对应的扩展名，档位不改会写出「假 flac」。</p>
//      */
//     private void correctBrTypeAfterDecrypt(DownloadInfo downloadInfo, DownloadUrlResult result,
//                                            QishuiAudioDecryptor.DecryptResult decryptResult) {
//         PlugBrType current = PlugBrType.findById(downloadInfo.getDownloadBrType());
//         String extension = decryptResult.getExtension();
//         PlugBrType effective;
//         if (".flac".equalsIgnoreCase(extension)) {
//             effective = (current != null && "flac".equalsIgnoreCase(current.getType()))
//                     ? current : PlugBrType.QISHUI_FLAC_2000;
//         } else {
//             long bitrate = 0L;
//             if (result.getOtherData() != null) {
//                 try {
//                     bitrate = Long.parseLong(result.getOtherData().getOrDefault("bitrate", "0"));
//                 } catch (NumberFormatException ignored) {
//                 }
//             }
//             effective = (current != null && "m4a".equalsIgnoreCase(current.getType()))
//                     ? current : PlugBrType.findByPlugNameAndBit(PLUG_NAME, bitFromBitrateValue(bitrate));
//             if (effective == null) {
//                 effective = PlugBrType.QISHUI_M4A_320;
//             }
//         }
//         if (!effective.getId().equals(downloadInfo.getDownloadBrType())) {
//             log.warn("汽水音乐解密后编码为 {}，下载档位 {} 已修正为 {}",
//                     extension, downloadInfo.getDownloadBrType(), effective.getId());
//             downloadInfo.setDownloadBrType(effective.getId());
//         }
//     }

//     /**
//      * 校验文件头，确认落盘内容是真音频（避免把 403/风控页面当成音频写出去）
//      */
//     private boolean isAudioPayload(File file) {
//         if (file == null || !file.isFile() || file.length() < 16) {
//             return false;
//         }
//         byte[] head = new byte[16];
//         try (java.io.InputStream inputStream = java.nio.file.Files.newInputStream(file.toPath())) {
//             if (inputStream.read(head) < 12) {
//                 return false;
//             }
//         } catch (Exception e) {
//             return false;
//         }
//         String ascii = new String(head, StandardCharsets.ISO_8859_1);
//         return ascii.startsWith("fLaC") || ascii.contains("ftyp") || ascii.startsWith("ID3")
//                 || (head[0] == (byte) 0xFF && (head[1] & 0xE0) == 0xE0);
//     }

//     // ==================================================================== 专辑/歌手批量下载

//     @Override
//     public ArrayList<DownloadInfo> downloadAlbum(String albumsId, PlugBrType brType, List<String> artists,
//                                                  Boolean isAudioBook, String albumName) {
//         ArrayList<DownloadInfo> downloadInfos = new ArrayList<>();
//         List<Music> musicList = getAlbumSongByAlbumsId(albumsId);
//         for (Music music : musicList) {
//             if (Boolean.TRUE.equals(isAudioBook)) {
//                 music.setMusicAlbum(albumName);
//                 music.setMusicArtists(artists);
//             }
//             DownloadInfo downloadInfo = super.musicToDownloadInfo(music, brType, isAudioBook);
//             if (downloadInfo != null) {
//                 downloadInfos.add(downloadInfo);
//             }
//         }
//         return downloadInfos;
//     }

//     @Override
//     public List<DownloadInfo> downloadArtistAllSong(String artistId, PlugBrType brType) {
//         List<DownloadInfo> downloadInfos = new ArrayList<>();
//         for (Album album : getAlbumsByArtist(artistId)) {
//             if (StringUtils.isBlank(album.getAlbumId())) {
//                 continue;
//             }
//             List<String> artists = new ArrayList<>();
//             if (StringUtils.isNotBlank(album.getAlbumArtist())) {
//                 artists.add(album.getAlbumArtist());
//             }
//             downloadInfos.addAll(downloadAlbum(album.getAlbumId(), brType, artists, false, album.getAlbumName()));
//         }
//         return downloadInfos;
//     }

//     @Override
//     public List<DownloadInfo> downloadArtistAllAlbum(String artistId, PlugBrType brType) {
//         return downloadArtistAllSong(artistId, brType);
//     }

//     // ==================================================================== 扫码登录

//     /**
//      * 获取登录二维码（并把二维码信息写入配置、异步启动扫码状态轮询）
//      *
//      * @return 二维码信息；失败返回 null
//      */
//     public QishuiQr getQrImage() {
//         QishuiQr qr = QishuiQrLoginHelp.getLoginQr(config);
//         if (qr == null) {
//             return null;
//         }
//         SimplePropertyPreFilter filter = new SimplePropertyPreFilter();
//         //base64Data 与 qrcode 内容重复、upstreamQrcode 是上游原图（十几 KB），落库时都排除
//         filter.getExcludes().add("base64Data");
//         filter.getExcludes().add("upstreamQrcode");
//         saveQrToConfig(JSON.toJSONString(qr, filter));
//         //异步监听扫码状态；调用方自己轮询时必须关掉，否则两路轮询会把 passport 打到限流（error_code=7）
//         if (autoCheckQrStatus) {
//             syncCheckQrCodeStatus();
//         }
//         return qr;
//     }

//     /**
//      * 是否在取码后自动异步监听扫码状态
//      * <p>
//      * 默认开启（前端只取码、由后端后台完成登录）。若调用方自己轮询
//      * {@link #checkQrCodeStatus()}，必须置 false，否则两路并发轮询会触发上游
//      * {@code error_code=7 访问太频繁}，扫码后反而拿不到确认结果。
//      * </p>
//      */
//     public void setAutoCheckQrStatus(boolean autoCheckQrStatus) {
//         this.autoCheckQrStatus = autoCheckQrStatus;
//     }

//     /**
//      * 二维码信息写入配置
//      * <p>
//      * 正常走 DB；当配置行缺失（update 更新 0 行）或 DB 不可用时，退化为只写内存缓存，
//      * 保证 {@link #checkQrCodeStatus()} 仍能读到 token，不至于二维码拿到却无法轮询。
//      * </p>
//      */
//     private void saveQrToConfig(String qrJson) {
//         try {
//             SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_QRCODE, qrJson);
//         } catch (Exception e) {
//             log.warn("汽水音乐二维码信息写入数据库失败，已退化为内存缓存：{}", e.getMessage());
//             SqConfig sqConfig = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_QISHUI_QRCODE);
//             if (sqConfig == null) {
//                 sqConfig = new SqConfig();
//                 sqConfig.setConfigKey(SetConfigEnum.PLUG_QISHUI_QRCODE.getKey());
//                 sqConfig.setConfigName(SetConfigEnum.PLUG_QISHUI_QRCODE.getDescribe());
//             }
//             sqConfig.setConfigValue(qrJson);
//             SqConfigCache.sqConfigMap.put(SetConfigEnum.PLUG_QISHUI_QRCODE.getKey(), sqConfig);
//         }
//     }

//     /**
//      * 检查当前二维码的扫码状态
//      */
//     public QishuiQrEventResult checkQrCodeStatus() {
//         String configValue = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_QRCODE);
//         if (StringUtils.isBlank(configValue)) {
//             return new QishuiQrEventResult().setQrCodeLoginEvents(QishuiQrStatus.STOP);
//         }
//         QishuiQr qr;
//         try {
//             qr = JSONObject.parseObject(configValue, QishuiQr.class);
//         } catch (Exception e) {
//             log.error("汽水音乐二维码信息解析失败", e);
//             qr = null;
//         }
//         if (qr == null || StringUtils.isBlank(qr.getToken())) {
//             return new QishuiQrEventResult().setQrCodeLoginEvents(QishuiQrStatus.STOP);
//         }
//         QishuiQrEventResult result = QishuiQrLoginHelp.checkQrConnect(config, qr.getToken(), qr.getCookie());
//         result.setQishuiQr(qr);
//         return result;
//     }

//     /**
//      * 异步监听二维码的扫码状态（参考 QQHander：虚拟线程池 + Future 轮询 + 超时取消）
//      */
//     public void syncCheckQrCodeStatus() {
//         new Thread(() -> {
//             //关闭以前的全部任务
//             if (qrCodeCheckFuture != null && !qrCodeCheckFuture.isDone()) {
//                 qrCodeCheckFuture.cancel(true);
//             }
//             long pollInterval = config.qrPollIntervalMsOrDefault();
//             long timeout = config.qrExpireSecondsOrDefault() * 1000L;
//             long startTime = System.currentTimeMillis();
//             Callable<QishuiQrEventResult> task = this::checkQrCodeStatus;
//             qrCodeCheckFuture = executorService.submit(task);
//             while (System.currentTimeMillis() - startTime < timeout) {
//                 try {
//                     Thread.sleep(pollInterval);
//                 } catch (InterruptedException e) {
//                     log.error("线程在等待汽水音乐二维码检查任务时被中断", e);
//                     Thread.currentThread().interrupt();
//                     break;
//                 }
//                 if (!qrCodeCheckFuture.isDone()) {
//                     continue;
//                 }
//                 try {
//                     QishuiQrEventResult result = qrCodeCheckFuture.get();
//                     QishuiQrStatus status = result == null ? null : result.getQrCodeLoginEvents();
//                     if (status == null) {
//                         //本次轮询失败，重新提交任务
//                         qrCodeCheckFuture = executorService.submit(task);
//                         continue;
//                     }
//                     if (status == QishuiQrStatus.CONFIRMED) {
//                         if (StringUtils.isNotBlank(result.getSessionid())) {
//                             saveSession(result.getSessionid(), result.getRawCookie());
//                             log.info("汽水音乐扫码登录成功");
//                             getUserInfo();
//                         }
//                         break;
//                     }
//                     if (status == QishuiQrStatus.EXPIRED || status == QishuiQrStatus.STOP) {
//                         log.warn("汽水音乐二维码检查终止：{}", status.getDescribe());
//                         break;
//                     }
//                     qrCodeCheckFuture = executorService.submit(task);
//                 } catch (InterruptedException e) {
//                     log.error("线程在获取汽水音乐二维码检查任务结果时被中断", e);
//                     Thread.currentThread().interrupt();
//                     break;
//                 } catch (java.util.concurrent.CancellationException e) {
//                     //被新的监听任务 cancel 掉，属于正常替换，不必打印堆栈
//                     log.debug("汽水音乐二维码检查任务已被新任务取代，当前监听退出");
//                     break;
//                 } catch (ExecutionException e) {
//                     log.error("获取汽水音乐二维码检查任务结果时发生错误", e);
//                     break;
//                 }
//             }
//             if (qrCodeCheckFuture != null && !qrCodeCheckFuture.isDone()) {
//                 qrCodeCheckFuture.cancel(true);
//                 log.warn("汽水音乐二维码检查任务在超时时间内未完成并已被取消");
//             }
//         }).start();
//     }

//     /**
//      * 保存登录态
//      */
//     public void saveSession(String sessionid, String rawCookie) {
//         if (StringUtils.isBlank(sessionid)) {
//             return;
//         }
//         SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_SESSIONID, sessionid);
//         if (StringUtils.isNotBlank(rawCookie)) {
//             SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_COOKIE, rawCookie);
//         }
//         QishuiRequestUtil.syncSessionToCookieJar(sessionid);
//     }

//     // ==================================================================== App 端纯请求登录

//     /**
//      * 发送汽水音乐 App 端登录短信验证码（纯请求，不依赖手机/模拟器/Frida）
//      * <p>
//      * 接口 {@code POST /passport/mobile/send_code/}，参数 xorHex、公共参数放表单 body。
//      * 成功后验证码上下文（mobile_ticket / csrf / cookie）暂存在
//      * {@link QishuiAppLoginClient} 内，紧接着调用 {@link #appSmsLogin(String, String)} 即可。
//      * </p>
//      *
//      * @param mobile 11 位手机号
//      */
//     public QishuiAppLoginClient.LoginResult sendAppSmsCode(String mobile) {
//         return QishuiAppLoginClient.sendSmsCode(config, mobile);
//     }

//     /**
//      * App 端短信验证码登录
//      *
//      * @param mobile 手机号
//      * @param code   短信验证码
//      */
//     public QishuiAppLoginClient.LoginResult appSmsLogin(String mobile, String code) {
//         QishuiAppLoginClient.LoginResult result = QishuiAppLoginClient.smsLogin(config, mobile, code);
//         return finalizeAppLogin(result, mobile, "短信验证码登录");
//     }

//     /**
//      * 登录成功则把 App 端 sessionid 落库（{@code plug.qishui.app.sessionid}），供 media_v2 脱机使用
//      */
//     private QishuiAppLoginClient.LoginResult finalizeAppLogin(QishuiAppLoginClient.LoginResult result, String mobile,
//                                                              String action) {
//         if (result == null) {
//             return null;
//         }
//         if (result.isSuccess() && StringUtils.isNotBlank(result.getSessionid())) {
//             QishuiAppLoginClient.saveAppSessionid(result);
//             log.info("汽水音乐 App 端{}成功，App sessionid 已写入配置（{}...）", action,
//                     result.getSessionid().substring(0, Math.min(8, result.getSessionid().length())));
//         } else if (result.isSuccess()) {
//             //上游返回 success 却没有下发 sessionid（可能需要二次验证/风控拦截），按失败返回更明确
//             result.setSuccess(false);
//             if (StringUtils.isBlank(result.getDescription())) {
//                 result.setDescription("登录返回成功但未下发 sessionid（可能触发风控或多步验证）");
//             }
//         }
//         return result;
//     }

//     /**
//      * App 端登录态概览：是否已有 App sessionid（media_v2 凭证）、来源（系统属性/数据库/yml）
//      *
//      * @return 状态 Map
//      */
//     public Map<String, Object> getAppLoginStatus() {
//         String sid = QishuiMediaV2Client.resolveAppSessionid(config);
//         Map<String, Object> status = new LinkedHashMap<>();
//         boolean has = StringUtils.isNotBlank(sid);
//         status.put("appSessionidPresent", has);
//         status.put("appSessionidMasked", has ? sid.substring(0, Math.min(8, sid.length())) + "..." : "");
//         status.put("source", has ? QishuiMediaV2Client.resolveAppSessionidSource(config) : "none");
//         status.put("webLoginValid", false);
//         try {
//             status.put("webLoginValid", Boolean.TRUE.equals(getLoginStatus()));
//         } catch (Exception ignored) {
//             //忽略：没有 Web 登录也不影响 App 端脱机
//         }
//         return status;
//     }

//     /**
//      * 查询当前下载通道模式及两套通道的就绪状态（供设置页展示，便于切换）
//      */
//     public Map<String, Object> getDownloadModeStatus() {
//         QishuiDownloadMode mode = config.downloadMode();
//         Map<String, Object> status = new LinkedHashMap<>(8);
//         status.put("mode", mode.getValue());
//         status.put("describe", mode.getDescribe());
//         status.put("appSessionReady", QishuiMediaV2Client.hasAppSessionid(config));
//         status.put("loginMode", "sms");
//         status.put("webLoginReady", QishuiRequestUtil.hasLogin());
//         Map<String, Map<String, String>> modes = new LinkedHashMap<>(3);
//         for (QishuiDownloadMode item : QishuiDownloadMode.values()) {
//             Map<String, String> one = new LinkedHashMap<>(2);
//             one.put("value", item.getValue());
//             one.put("describe", item.getDescribe());
//             modes.put(item.getValue(), one);
//         }
//         status.put("available", modes);
//         return status;
//     }

//     /**
//      * 切换下载通道模式（写库，立即生效）。
//      *
//      * @param mode auto / android / pc（兼容 app / web 别名），为空时恢复 auto
//      */
//     public Map<String, Object> setDownloadMode(String mode) {
//         QishuiDownloadMode parsed = QishuiDownloadMode.from(mode);
//         SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_DOWNLOAD_MODE, parsed.getValue());
//         config.setDownloadMode(parsed.getValue());
//         log.info("汽水音乐下载通道模式已切换为 {}（{}）", parsed.getValue(), parsed.getDescribe());
//         return getDownloadModeStatus();
//     }

//     /**
//      * 获取登录状态是否有效
//      */
//     public Boolean getLoginStatus() {
//         //短信登录写入的 App sessionid 是当前唯一登录态（搜索 / 详情 / media_v2 共用）
//         if (QishuiMediaV2Client.hasAppSessionid(config)) {
//             return true;
//         }
//         if (!QishuiRequestUtil.hasLogin()) {
//             return false;
//         }
//         JSONObject json = fetchMe();
//         if (json == null) {
//             log.warn("汽水音乐登录态校验失败（接口无有效响应）");
//             return false;
//         }
//         return firstJson(json, "my_info", "myInfo", "user", "profile", "account") != null;
//     }

//     /**
//      * 获取并缓存当前用户信息
//      */
//     public QishuiSession getUserInfo() {
//         if (!QishuiRequestUtil.hasLogin()) {
//             return null;
//         }
//         JSONObject json = fetchMe();
//         if (json == null) {
//             return null;
//         }
//         QishuiSession session = new QishuiSession();
//         session.setSessionid(QishuiRequestUtil.firstNonBlank(
//                 QishuiMediaV2Client.resolveAppSessionid(config),
//                 SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_SESSIONID)));
//         session.setCookie(SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_COOKIE));
//         session.setLoginTime(System.currentTimeMillis());
//         JSONObject info = firstJson(json, "my_info", "myInfo", "user", "profile", "account");
//         if (info == null) {
//             info = json;
//         }
//         JSONObject base = firstJson(info, "user_info", "userInfo", "base_info", "baseInfo");
//         if (base == null) {
//             base = info;
//         }
//         session.setUserId(QishuiRequestUtil.firstNonBlank(
//                 QishuiRequestUtil.getString(base, "id"),
//                 QishuiRequestUtil.getString(base, "uid"),
//                 QishuiRequestUtil.getString(base, "user_id"),
//                 QishuiRequestUtil.getString(info, "id")));
//         session.setNickname(QishuiRequestUtil.firstNonBlank(
//                 base.getString("nickname"), base.getString("name"), base.getString("nick_name"),
//                 info.getString("nickname"), info.getString("name")));
//         session.setDouyinId(QishuiRequestUtil.firstNonBlank(
//                 base.getString("douyin_id"), base.getString("douyinId"),
//                 base.getString("unique_id"), base.getString("uniqueId")));
//         session.setAvatarUrl(QishuiRequestUtil.firstNonBlank(
//                 QishuiRequestUtil.pickUrl(base.getJSONObject("avatar_thumb")),
//                 QishuiRequestUtil.pickUrl(base.getJSONObject("avatar_larger")),
//                 base.getString("avatar_url"), base.getString("avatarUrl")));
//         Boolean vip = base.getBoolean("is_vip");
//         if (vip == null) {
//             vip = base.getBoolean("isVip");
//         }
//         session.setVip(vip);
//         SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_USER_INFO, JSON.toJSONString(session));
//         log.info("汽水音乐当前登录用户：{}", session.getNickname());
//         return session;
//     }

//     /**
//      * 查询会员 / 免费VIP / 看广告奖励状态
//      * <p>
//      * 走官方 {@code /luna/pc/commerce/v2/commerce_info}，免登录也能读到活动配置与日历，
//      * 只是未登录时读不到「当前账号」的领取进度。
//      * </p>
//      * <p>
//      * <b>判定口径（2026-12-14 实测修正）：</b>手机端每天能领的「看广告领 VIP」走的是
//      * {@code incentive} 通道，不是 {@code activity_free_vip}——后者是 2023-08-12 ~ 2023-09-03
//      * 那期早已结束的老活动（{@code latest_apply_date} 停在 2023-08-26），对它调
//      * {@code apply_free_vip} 只会拿到 {@code apply_status=13}（活动已结束）。
//      * 因此「今天能不能领」以 {@code incentive} 当天任务为准。
//      * </p>
//      *
//      * @return 结构化状态，永不返回 null
//      */
//     public QishuiVipInfo queryVipInfo() {
//         JSONObject json = QishuiCommerceApi.commerceInfo(config);
//         QishuiVipInfo info = QishuiCommerceApi.parse(json);
//         if (json == null) {
//             info.setMessage("会员信息查询失败（网络异常或上游拒绝）");
//             return info;
//         }
//         Integer todayReward = info.getIncentiveTodayRewardSeconds();
//         boolean todayDone = Boolean.TRUE.equals(info.getIncentiveTodayCompleted());
//         if (todayReward != null && todayReward > 0) {
//             //今天的激励任务才是真正的「每日可领」
//             info.setTodayClaimable(!todayDone);
//             info.setTodayClaimed(todayDone);
//             if (todayDone) {
//                 info.setMessage("今天的看广告奖励已领取（" + humanDuration(todayReward) + " 畅听）");
//             } else {
//                 info.setMessage("今天可领 " + humanDuration(todayReward)
//                         + " 畅听：请在手机汽水音乐 App 内看广告领取，领取后刷新查看"
//                         + "（GET /api/plug/qishui/vipInfo，或先 GET /api/plug/qishui/refreshCookie）");
//             }
//             return info;
//         }
//         if (Boolean.TRUE.equals(info.getTodayClaimed())) {
//             info.setMessage("今天已领取免费VIP");
//         } else if (Boolean.TRUE.equals(info.getTodayClaimable())) {
//             info.setMessage("今天可以领取免费VIP");
//         } else {
//             info.setMessage("今天没有可领的奖励任务（当前活动已结束或无额度）");
//         }
//         return info;
//     }

//     /**
//      * 秒数转成人话：3600 → 「1 小时」，1500 → 「25 分钟」
//      */
//     private static String humanDuration(int seconds) {
//         if (seconds <= 0) {
//             return "0 分钟";
//         }
//         if (seconds % 3600 == 0) {
//             return (seconds / 3600) + " 小时";
//         }
//         return (seconds / 60) + " 分钟";
//     }

//     /**
//      * 核销看广告奖励
//      * <p>
//      * {@code transaction_id} 由广告 SDK 在真实播放完广告后下发，服务端会向广告平台核对曝光；
//      * 因此这里<b>不做任何伪造</b>，只负责把外部拿到的真实 id 提交并回读最新状态。
//      * </p>
//      *
//      * @param transactionId 广告回传的交易号
//      * @return 核销后（或失败时当前）的最新状态
//      */
//     public QishuiVipInfo claimAdReward(String transactionId) {
//         QishuiVipInfo info = queryVipInfo();
//         if (!QishuiRequestUtil.hasLogin()) {
//             info.setMessage("未登录，请先通过短信登录后再核销广告奖励");
//             return info;
//         }
//         if (StringUtils.isBlank(transactionId)) {
//             info.setMessage("transaction_id 为空，无法核销（该值只能由广告 SDK 真实回调产生）");
//             return info;
//         }
//         JSONObject resp = QishuiCommerceApi.validateReward(config, transactionId);
//         if (resp == null) {
//             info.setMessage("广告奖励核销请求失败（网络异常）");
//             return info;
//         }
//         if (QishuiCommerceApi.isNotLogin(resp)) {
//             info.setMessage("登录已失效，请重新短信登录");
//             return info;
//         }
//         if (!QishuiCommerceApi.isSuccess(resp)) {
//             String upstreamMsg = QishuiCommerceApi.statusMessage(resp);
//             info.setMessage("广告奖励核销失败：" + (StringUtils.isBlank(upstreamMsg) ? "上游返回异常" : upstreamMsg));
//             info.setRaw(resp.toJSONString());
//             log.warn("汽水音乐广告奖励核销失败：code={} msg={}",
//                     resp.getIntValue("status_code", -1), upstreamMsg);
//             return info;
//         }
//         boolean transactionSuccess = Boolean.TRUE.equals(resp.getBoolean("transaction_success"));
//         QishuiVipInfo after = QishuiCommerceApi.parse(QishuiCommerceApi.commerceInfo(config));
//         after.setMessage(transactionSuccess ? "广告奖励核销成功" : "上游未确认该笔奖励（transaction_success=false）");
//         log.info("汽水音乐广告奖励核销：transactionSuccess={} 畅听到期={}",
//                 transactionSuccess, after.getPlayExpireAt());
//         return after;
//     }

//     /**
//      * 查询广告位素材
//      * <p>
//      * 仅用于查看当前账号/设备是否有可用的激励视频广告位；PC 端通常返回空，
//      * 广告本身需要客户端 SDK 播放，本插件不参与播放。
//      * </p>
//      *
//      * @param slotId 广告位 id，可空
//      * @return 上游 JSON；失败返回 null
//      */
//     public JSONObject getMediaAds(String slotId) {
//         if (!QishuiRequestUtil.hasLogin()) {
//             log.warn("汽水音乐查询广告位失败：未登录");
//             return null;
//         }
//         return QishuiCommerceApi.mediaAds(config, slotId);
//     }

//     /**
//      * 获取当前用户歌单（监听歌单数据源）
//      */
//     public List<JSONObject> getUserPlaylists() {
//         List<JSONObject> playlists = new ArrayList<>();
//         if (!QishuiRequestUtil.hasLogin()) {
//             return playlists;
//         }
//         Map<String, String> query = new LinkedHashMap<>(4);
//         query.put("aid", config.getAid());
//         query.put("iid", config.getIid());
//         query.put("version_code", config.getVersionCode());
//         JSONObject json = QishuiRequestUtil.get(config, config.getMyPlaylistUrl(), query);
//         if (json == null) {
//             return playlists;
//         }
//         JSONArray array = json.getJSONArray("playlists");
//         if (array == null) {
//             JSONObject data = json.getJSONObject("data");
//             if (data != null) {
//                 array = data.getJSONArray("playlists");
//             }
//         }
//         if (array != null) {
//             for (int i = 0; i < array.size(); i++) {
//                 JSONObject item = array.getJSONObject(i);
//                 if (item != null) {
//                     playlists.add(item);
//                 }
//             }
//         }
//         return playlists;
//     }

//     /**
//      * 获取当前用户收藏（混合内容，监听歌单数据源）
//      */
//     public List<JSONObject> getMyCollectionMixed() {
//         List<JSONObject> collections = new ArrayList<>();
//         if (!QishuiRequestUtil.hasLogin()) {
//             return collections;
//         }
//         Map<String, String> query = new LinkedHashMap<>(2);
//         query.put("aid", config.getAid());
//         JSONObject json = QishuiRequestUtil.get(config, config.getMyCollectionMixedUrl(), query);
//         if (json == null) {
//             return collections;
//         }
//         JSONArray array = json.getJSONArray("mixed_collections");
//         if (array == null) {
//             JSONObject data = json.getJSONObject("data");
//             if (data != null) {
//                 array = data.getJSONArray("mixed_collections");
//             }
//         }
//         if (array != null) {
//             for (int i = 0; i < array.size(); i++) {
//                 JSONObject item = array.getJSONObject(i);
//                 if (item != null) {
//                     collections.add(item);
//                 }
//             }
//         }
//         return collections;
//     }

//     /**
//      * 是否已有可用登录态（短信登录写入的 App sessionid 或兼容的 Web 登录态）
//      */
//     private boolean QishuiLoginConfigured() {
//         return QishuiMediaV2Client.hasAppSessionid(config) || QishuiRequestUtil.hasLogin();
//     }

//     /**
//      * 插件初始化：校验登录态；开启「自动刷新登录信息」时顺带刷新用户信息
//      * <p>
//      * 为避免网络异常拖慢服务启动，只有开启「自动刷新登录信息」时才真正发起校验请求；
//      * 否则仅做本地配置判断，登录态可通过 /api/plug/qishui/refreshCookie 手动刷新。
//      * </p>
//      *
//      * @return 插件是否可用（未登录也返回 true，因为搜索、详情与官方免费音源仍可尝试）
//      */
//     public boolean initPlug() {
//         if (!QishuiLoginConfigured()) {
//             log.info("汽水音乐未登录：请通过短信登录获取 App sessionid；未登录仅支持专辑/歌手/歌曲查询与官方免费音源");
//             return true;
//         }
//         if (!Boolean.parseBoolean(SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN))) {
//             log.info("汽水音乐已配置登录态（未开启自动刷新，跳过启动校验）");
//             return true;
//         }
//         if (!Boolean.TRUE.equals(getLoginStatus())) {
//             log.error("汽水音乐登录已失效，请重新短信登录");
//             return false;
//         }
//         getUserInfo();
//         log.info("汽水音乐登录态正常");
//         return true;
//     }

//     // ==================================================================== 内部：接口调用

//     /**
//      * 构造汽水搜索请求参数
//      * <p>
//      * 关键点（已实测）：
//      * <ul>
//      *     <li>关键词参数名是 <b>q</b>，用错会返回空响应</li>
//      *     <li>服务端固定每页 20 条，count 会被忽略，分页只能靠 cursor 偏移</li>
//      * </ul>
//      * </p>
//      *
//      * @param keyword   关键词
//      * @param pageIndex 页码（从 1 开始）
//      */
//     private JSONObject buildSearchBody(String keyword, int pageIndex) {
//         JSONObject body = new JSONObject();
//         body.put("q", keyword);
//         body.put("cursor", String.valueOf((long) (pageIndex - 1) * SEARCH_PAGE_SIZE));
//         body.put("search_id", "");
//         body.put("search_method", "track");
//         body.put("from_search_id", "");
//         body.put("search_scene", "");
//         return body;
//     }

//     /**
//      * h5 搜索通道（2026-12-14 实测可用，替代已废弃的 /luna/search/**）
//      * <p>
//      * 放行条件<b>三者缺一不可</b>，少一个就不出数据：
//      * <ul>
//      *     <li>必须 <b>POST</b>（GET 直接 404）</li>
//      *     <li>query 必须带 <b>device_platform=web</b>（缺了返回 {@code empty_search}）</li>
//      *     <li>必须带<b>登录 Cookie</b>（缺了返回 {@code 1000016 登录状态已失效}）</li>
//      * </ul>
//      * 搜索条件（q/cursor/search_id/search_method/from_search_id/search_scene）全部放在 POST body 里。
//      * </p>
//      *
//      * @param path      分类路径（/luna/h5/search/{track|all|artist|album|playlist}）
//      * @param keyword   关键词
//      * @param pageIndex 页码（从 1 开始）
//      * @return {@code result_groups} 结构的 JSON；失败返回 null
//      */
//     private JSONObject postH5Search(String path, String keyword, int pageIndex) {
//         if (StringUtils.isBlank(path)) {
//             return null;
//         }
//         Map<String, String> query = new LinkedHashMap<>(2);
//         query.put("device_platform", "web");
//         JSONObject json = QishuiRequestUtil.postJson(config, path, query, buildSearchBody(keyword, pageIndex));
//         if (json != null) {
//             log.info("汽水音乐搜索命中 path={}，关键词={}，返回键={}", path, keyword, json.keySet());
//         }
//         return json;
//     }

//     /**
//      * 单曲搜索（h5 POST 通道）
//      *
//      * @param keyword   关键词
//      * @param pageIndex 页码（从 1 开始）
//      * @return 首个非空响应的 JSON；全部失败返回 null
//      */
//     private JSONObject searchTrack(String keyword, int pageIndex) {
//         return postH5Search(config.getSearchTrackUrl(), keyword, pageIndex);
//     }

//     private JSONObject searchMixed(String keyword, int pageIndex) {
//         return searchWithFallback(config.getSearchMixedUrl(), keyword, pageIndex);
//     }

//     private JSONObject searchArtist(String keyword, int pageIndex) {
//         return searchWithFallback(config.getSearchArtistUrl(), keyword, pageIndex);
//     }

//     private JSONObject searchAlbum(String keyword, int pageIndex) {
//         return searchWithFallback(config.getSearchAlbumUrl(), keyword, pageIndex);
//     }

//     private JSONObject searchPlaylists(String keyword, int pageIndex) {
//         return searchWithFallback(config.getSearchPlaylistUrl(), keyword, pageIndex);
//     }

//     /**
//      * 按分类搜索，失败自动回退到 all 聚合
//      *
//      * @param primaryPath 首选分类路径
//      * @param keyword     关键词
//      * @param pageIndex   页码
//      * @return 首个非空响应；全部失败返回 null
//      */
//     private JSONObject searchWithFallback(String primaryPath, String keyword, int pageIndex) {
//         JSONObject json = postH5Search(primaryPath, keyword, pageIndex);
//         if (json != null) {
//             return json;
//         }
//         String all = config.getSearchMixedUrl();
//         if (StringUtils.isNotBlank(all) && !all.equals(primaryPath)) {
//             log.warn("汽水音乐分类搜索 path={} 未返回，回退 all 聚合", primaryPath);
//             return postH5Search(all, keyword, pageIndex);
//         }
//         return null;
//     }

//     /**
//      * 单曲搜索兜底（歌手/专辑搜索退化用，避免重复请求两次）
//      */
//     private JSONObject searchTrackForFallback(String keyword, int pageIndex) {
//         JSONObject json = searchTrack(keyword, pageIndex);
//         if (json == null || extractTracks(json).isEmpty()) {
//             json = searchMixed(keyword, pageIndex);
//         }
//         return json;
//     }

//     /**
//      * 免登录歌曲详情（含歌词与播放信息）
//      */
//     private JSONObject getH5SeoTrack(String trackId) {
//         if (StringUtils.isBlank(trackId)) {
//             return null;
//         }
//         Map<String, String> query = new LinkedHashMap<>(2);
//         query.put("track_id", trackId);
//         query.put("device_platform", "web");
//         return QishuiRequestUtil.get(config, config.getH5SeoTrackUrl(), query);
//     }

//     /**
//      * PC 歌曲详情
//      */
//     private JSONObject getTrackDetail(String trackId) {
//         Map<String, String> query = new LinkedHashMap<>(2);
//         query.put("track_id", trackId);
//         // h5 通道的放行条件：必须带 device_platform=web，否则只回 risk_result=0 的空壳
//         query.put("device_platform", "web");
//         return QishuiRequestUtil.get(config, config.getTrackDetailUrl(), query);
//     }

//     /**
//      * 当前用户信息
//      */
//     private JSONObject fetchMe() {
//         Map<String, String> query = new LinkedHashMap<>(1);
//         query.put("aid", config.getAid());
//         return QishuiRequestUtil.get(config, config.getMeUrl(), query);
//     }

//     /**
//      * 分享页：专辑
//      */
//     private JSONObject shareAlbumPage(String albumId) {
//         Map<String, String> query = new LinkedHashMap<>(1);
//         query.put("album_id", albumId);
//         JSONObject routerData = QishuiRequestUtil.shareRouterData(config, config.getShareAlbumUrl(), query);
//         return QishuiRequestUtil.loaderPage(routerData, "album_page", "albumPage");
//     }

//     /**
//      * 分享页：歌手
//      */
//     private JSONObject shareArtistPage(String artistId) {
//         Map<String, String> query = new LinkedHashMap<>(1);
//         query.put("artist_id", artistId);
//         JSONObject routerData = QishuiRequestUtil.shareRouterData(config, config.getShareArtistUrl(), query);
//         return QishuiRequestUtil.loaderPage(routerData, "artist_page", "artistPage");
//     }

//     /**
//      * 分享页：歌单
//      */
//     private JSONObject sharePlaylistPage(String playlistId) {
//         Map<String, String> query = new LinkedHashMap<>(1);
//         query.put("playlist_id", playlistId);
//         JSONObject routerData = QishuiRequestUtil.shareRouterData(config, config.getSharePlaylistUrl(), query);
//         return QishuiRequestUtil.loaderPage(routerData, "playlist_page", "playlistPage");
//     }

//     /**
//      * 分享页：歌曲
//      */
//     private JSONObject shareTrackPage(String trackId) {
//         Map<String, String> query = new LinkedHashMap<>(1);
//         query.put("track_id", trackId);
//         JSONObject routerData = QishuiRequestUtil.shareRouterData(config, config.getShareTrackUrl(), query);
//         return QishuiRequestUtil.loaderPage(routerData, "track_page", "trackPage");
//     }

//     /**
//      * 歌单详情（/luna/playlist/detail）
//      */
//     private JSONObject playlistDetail(String playlistId) {
//         JSONObject body = new JSONObject();
//         body.put("playlist_id", playlistId);
//         body.put("playlist_type", 0);
//         body.put("count", 200);
//         return QishuiRequestUtil.postJson(config, config.getPlaylistDetailUrl(), null, body);
//     }

//     // ==================================================================== 内部：响应解析

//     /**
//      * 从搜索响应中取出所有 track 节点
//      */
//     private List<JSONObject> extractTracks(JSONObject json) {
//         List<JSONObject> tracks = new ArrayList<>();
//         if (json == null) {
//             return tracks;
//         }
//         JSONArray groups = json.getJSONArray("result_groups");
//         if (groups == null) {
//             return tracks;
//         }
//         for (int i = 0; i < groups.size(); i++) {
//             JSONObject group = groups.getJSONObject(i);
//             if (group == null) {
//                 continue;
//             }
//             JSONArray data = group.getJSONArray("data");
//             if (data == null) {
//                 continue;
//             }
//             for (int j = 0; j < data.size(); j++) {
//                 JSONObject track = unwrapTrack(data.getJSONObject(j));
//                 if (track != null) {
//                     tracks.add(track);
//                 }
//             }
//         }
//         return tracks;
//     }

//     /**
//      * 从 result_groups[].data[] 中取出指定实体（artist / playlist / album 等）
//      */
//     private List<JSONObject> extractEntities(JSONObject json, String... keys) {
//         List<JSONObject> nodes = new ArrayList<>();
//         if (json == null) {
//             return nodes;
//         }
//         JSONArray groups = json.getJSONArray("result_groups");
//         if (groups == null) {
//             return nodes;
//         }
//         for (int i = 0; i < groups.size(); i++) {
//             JSONObject group = groups.getJSONObject(i);
//             if (group == null) {
//                 continue;
//             }
//             JSONArray data = group.getJSONArray("data");
//             if (data == null) {
//                 continue;
//             }
//             for (int j = 0; j < data.size(); j++) {
//                 JSONObject resource = data.getJSONObject(j);
//                 if (resource == null) {
//                     continue;
//                 }
//                 JSONObject entity = resource.getJSONObject("entity");
//                 JSONObject source = entity == null ? resource : entity;
//                 for (String key : keys) {
//                     JSONObject node = source.getJSONObject(key);
//                     if (node == null && entity != null) {
//                         node = entity.getJSONObject(key);
//                     }
//                     if (node != null) {
//                         nodes.add(node);
//                         break;
//                     }
//                 }
//             }
//         }
//         return nodes;
//     }

//     /**
//      * 从资源节点中解出 track（兼容 track_wrapper.track）
//      */
//     private JSONObject unwrapTrack(JSONObject resource) {
//         if (resource == null) {
//             return null;
//         }
//         JSONObject entity = resource.getJSONObject("entity");
//         JSONObject source = entity == null ? resource : entity;
//         JSONObject wrapper = firstJson(source, "track_wrapper", "trackWrapper");
//         JSONObject track = wrapper == null ? null : wrapper.getJSONObject("track");
//         if (track == null) {
//             track = source.getJSONObject("track");
//         }
//         if (track == null) {
//             track = resource.getJSONObject("track");
//         }
//         if (track == null) {
//             //部分接口（专辑分享页 trackList、H5 推荐位）直接返回扁平曲目对象，没有 track 包装层
//             track = looksLikeTrack(source) ? source : (looksLikeTrack(resource) ? resource : null);
//         }
//         return track;
//     }

//     /**
//      * 判断节点本身就是一首曲目（没有 track 包装层时使用）
//      * <p>
//      * 用「数字 id + 曲目名 + album 对象 + 非空 artists」作为特征，
//      * 避免把视频（aweme_id 等）节点误判成曲目。
//      * </p>
//      */
//     private boolean looksLikeTrack(JSONObject node) {
//         if (node == null) {
//             return false;
//         }
//         if (StringUtils.isBlank(QishuiRequestUtil.getString(node, "id"))) {
//             return false;
//         }
//         if (StringUtils.isBlank(trackName(node))) {
//             return false;
//         }
//         JSONArray artists = node.getJSONArray("artists");
//         return node.getJSONObject("album") != null && artists != null && !artists.isEmpty();
//     }

//     /**
//      * track_v2 响应中解出 track 节点
//      */
//     private JSONObject unwrapTrackV2(JSONObject json) {
//         if (json == null) {
//             return null;
//         }
//         JSONObject wrapper = firstJson(json, "track_wrapper", "trackWrapper");
//         JSONObject track = wrapper == null ? null : wrapper.getJSONObject("track");
//         if (track == null) {
//             track = json.getJSONObject("track");
//         }
//         if (track == null) {
//             JSONObject data = json.getJSONObject("data");
//             if (data != null) {
//                 track = data.getJSONObject("track");
//             }
//         }
//         return track;
//     }

//     /**
//      * url_player_info 响应中解出 Data 节点（Result.Data）
//      */
//     private JSONObject unwrapUrlPlayerData(JSONObject json) {
//         if (json == null) {
//             return null;
//         }
//         JSONObject result = firstJson(json, "Result", "result");
//         JSONObject data = result == null ? null : firstJson(result, "Data", "data");
//         if (data == null) {
//             data = firstJson(json, "Data", "data");
//         }
//         return data;
//     }

//     /**
//      * 从 track 响应中收集歌手节点（去重）
//      */
//     private List<JSONObject> collectArtistsFromTracks(JSONObject json) {
//         List<JSONObject> nodes = new ArrayList<>();
//         Set<String> ids = new HashSet<>();
//         for (JSONObject track : extractTracks(json)) {
//             JSONArray artists = track.getJSONArray("artists");
//             if (artists == null) {
//                 continue;
//             }
//             for (int i = 0; i < artists.size(); i++) {
//                 JSONObject artist = artists.getJSONObject(i);
//                 if (artist == null) {
//                     continue;
//                 }
//                 String id = artistId(artist);
//                 String name = artistName(artist);
//                 String dedupKey = StringUtils.isNotBlank(id) ? id : name;
//                 if (StringUtils.isBlank(dedupKey) || !ids.add(dedupKey)) {
//                     continue;
//                 }
//                 nodes.add(artist);
//             }
//         }
//         return nodes;
//     }

//     /**
//      * 从 track 响应中收集专辑节点（去重）
//      */
//     private List<JSONObject> collectAlbumsFromTracks(JSONObject json) {
//         List<JSONObject> nodes = new ArrayList<>();
//         Set<String> ids = new HashSet<>();
//         for (JSONObject track : extractTracks(json)) {
//             JSONObject album = track.getJSONObject("album");
//             if (album == null) {
//                 continue;
//             }
//             String id = QishuiRequestUtil.getString(album, "id");
//             String name = QishuiRequestUtil.firstNonBlank(album.getString("name"), album.getString("title"));
//             String dedupKey = StringUtils.isNotBlank(id) ? id : name;
//             if (StringUtils.isBlank(dedupKey) || !ids.add(dedupKey)) {
//                 continue;
//             }
//             nodes.add(album);
//         }
//         return nodes;
//     }

//     /**
//      * 聚合搜索结果中按 id 匹配歌手
//      */
//     private JSONObject findArtistNode(String artistId) {
//         for (JSONObject node : extractEntities(searchMixed(artistId, 1), "artist")) {
//             if (artistId.equals(artistId(node))) {
//                 return node;
//             }
//         }
//         for (JSONObject node : collectArtistsFromTracks(searchTrackForFallback(artistId, 1))) {
//             if (artistId.equals(artistId(node))) {
//                 return node;
//             }
//         }
//         return null;
//     }

//     /**
//      * track → PlugSearchMusicResult
//      */
//     private PlugSearchMusicResult trackToSearchMusic(JSONObject track) {
//         if (track == null) {
//             return null;
//         }
//         String id = QishuiRequestUtil.getString(track, "id");
//         if (StringUtils.isBlank(id)) {
//             return null;
//         }
//         PlugSearchMusicResult item = new PlugSearchMusicResult();
//         item.setId(id);
//         item.setName(QishuiRequestUtil.firstNonBlank(trackName(track), "未知歌曲"));
//         item.setArtistName(QishuiRequestUtil.artistNames(track.getJSONArray("artists")));
//         item.setArtistids(QishuiRequestUtil.artistIds(track.getJSONArray("artists")));
//         JSONObject album = track.getJSONObject("album");
//         item.setAlbumName(album == null ? "" : QishuiRequestUtil.firstNonBlank(
//                 album.getString("name"), album.getString("title")));
//         item.setAlbumid(album == null ? "" : QishuiRequestUtil.getString(album, "id"));
//         item.setPic(QishuiRequestUtil.parseCoverFromTrack(track));
//         item.setDuration(String.valueOf(trackDuration(track)));
//         item.setPlugName(PLUG_NAME);
//         item.setBrTypes(supportedBrTypes(track));
//         item.setDataInfo(track);
//         return item;
//     }

//     /**
//      * playlist/album 节点 → PlugSearchAlbumResult
//      */
//     private PlugSearchAlbumResult nodeToSearchAlbum(JSONObject node) {
//         if (node == null) {
//             return null;
//         }
//         String id = QishuiRequestUtil.getString(node, "id");
//         String name = QishuiRequestUtil.firstNonBlank(node.getString("title"), node.getString("name"));
//         if (StringUtils.isBlank(id) && StringUtils.isBlank(name)) {
//             return null;
//         }
//         PlugSearchAlbumResult item = new PlugSearchAlbumResult();
//         item.setAlbumid(id);
//         item.setAlbumName(StringUtils.isBlank(name) ? "未知专辑" : name);
//         item.setPic(QishuiRequestUtil.parsePlaylistCover(node));
//         String countTracks = QishuiRequestUtil.firstNonBlank(
//                 QishuiRequestUtil.getString(node, "count_tracks"),
//                 QishuiRequestUtil.getString(node, "track_count"));
//         item.setTotal(StringUtils.isBlank(countTracks) ? "0" : countTracks);
//         JSONArray artists = node.getJSONArray("artists");
//         List<String> names = QishuiRequestUtil.artistNames(artists);
//         item.setArtistName(names.isEmpty() ? "" : String.join(",", names));
//         List<String> ids = QishuiRequestUtil.artistIds(artists);
//         item.setArtistid(ids.isEmpty() ? "" : ids.get(0));
//         item.setPlugName(PLUG_NAME);
//         item.setDataInfo(node);
//         return item;
//     }

//     /**
//      * 专辑分享页 → Album（含曲目）
//      */
//     private Album shareAlbumToAlbum(String albumId) {
//         JSONObject page = shareAlbumPage(albumId);
//         if (page == null) {
//             return null;
//         }
//         JSONObject info = page.getJSONObject("albumInfo");
//         Album album = new Album();
//         album.setAlbumId(albumId);
//         album.setAlbumName("未知专辑");
//         album.setAlbumArtist("未知歌手");
//         album.setAlbumImg("");
//         album.setAlbumTime(releaseDate(info));
//         List<Music> musics = new ArrayList<>();
//         if (info != null) {
//             album.setAlbumId(QishuiRequestUtil.firstNonBlank(QishuiRequestUtil.getString(info, "id"), albumId));
//             album.setAlbumName(QishuiRequestUtil.firstNonBlank(
//                     info.getString("name"), info.getString("title"), "未知专辑"));
//             List<String> artists = QishuiRequestUtil.artistNames(info.getJSONArray("artists"));
//             if (!artists.isEmpty()) {
//                 album.setAlbumArtist(String.join(",", artists));
//                 List<String> artistIds = QishuiRequestUtil.artistIds(info.getJSONArray("artists"));
//                 album.setAlbumArtistId(artistIds.isEmpty() ? "" : artistIds.get(0));
//             }
//             album.setAlbumImg(QishuiRequestUtil.parseCover(info));
//             album.setAlbumDescribe(QishuiRequestUtil.firstNonBlank(
//                     info.getString("description"), info.getString("intro")));
//             album.setDataInfo(info);
//         }
//         JSONArray trackList = page.getJSONArray("trackList");
//         if (trackList != null) {
//             for (int i = 0; i < trackList.size(); i++) {
//                 JSONObject track = unwrapTrack(trackList.getJSONObject(i));
//                 Music music = trackToMusic(track, null);
//                 if (music != null) {
//                     musics.add(music);
//                 }
//             }
//         }
//         album.setMusics(musics);
//         if (musics.isEmpty()) {
//             return album;
//         }
//         if (StringUtils.isBlank(album.getAlbumImg())) {
//             album.setAlbumImg(musics.get(0).getMusicImage());
//         }
//         return album;
//     }

//     /**
//      * 用曲目 id 反查所属专辑（兜底专辑 id 场景）
//      */
//     private Album albumByTrackId(String trackId) {
//         JSONObject h5 = getH5SeoTrack(trackId);
//         if (h5 == null) {
//             return null;
//         }
//         JSONObject seo = firstJson(h5, "seo_track", "seoTrack");
//         JSONObject track = seo == null ? null : seo.getJSONObject("track");
//         if (track == null) {
//             track = h5.getJSONObject("track");
//         }
//         JSONObject albumNode = track == null ? null : track.getJSONObject("album");
//         if (albumNode == null) {
//             return null;
//         }
//         Album album = new Album();
//         album.setAlbumId(QishuiRequestUtil.firstNonBlank(
//                 QishuiRequestUtil.getString(albumNode, "id"), FALLBACK_ALBUM_PREFIX + trackId));
//         album.setAlbumName(QishuiRequestUtil.firstNonBlank(albumNode.getString("name"), "未知专辑"));
//         album.setAlbumImg(QishuiRequestUtil.parseCover(albumNode));
//         album.setAlbumTime(releaseDate(albumNode));
//         List<String> artists = QishuiRequestUtil.artistNames(track.getJSONArray("artists"));
//         album.setAlbumArtist(artists.isEmpty() ? "未知歌手" : String.join(",", artists));
//         List<Music> musics = new ArrayList<>();
//         JSONArray albumTracks = h5.getJSONArray("album_tracks");
//         if (albumTracks != null) {
//             for (int i = 0; i < albumTracks.size(); i++) {
//                 JSONObject item = albumTracks.getJSONObject(i);
//                 Music music = trackToMusic(item == null ? null : item.getJSONObject("track"), null);
//                 if (music != null) {
//                     musics.add(music);
//                 }
//             }
//         }
//         album.setMusics(musics);
//         //H5 的 album_tracks 只带同专辑的少量曲目（实测常为 1 条），能用专辑分享页取全量时优先用分享页
//         String realAlbumId = normalizeNumericId(album.getAlbumId());
//         if (StringUtils.isNotBlank(realAlbumId)) {
//             Album fromShare = shareAlbumToAlbum(realAlbumId);
//             if (fromShare != null && fromShare.getMusics() != null && !fromShare.getMusics().isEmpty()) {
//                 return fromShare;
//             }
//         }
//         return album;
//     }

//     /**
//      * 歌单详情（/luna/playlist/detail）→ Album
//      */
//     private Album playlistToAlbum(String playlistId) {
//         //参考 soda.py：GET /luna/pc/playlist/detail + cursor 分页，media_resources 里逐页取曲目
//         JSONObject playlist = null;
//         List<JSONObject> trackNodes = new ArrayList<>();
//         Set<String> seenTrackIds = new HashSet<>();
//         int totalTracks = 0;
//         for (int page = 0; page < MAX_PLAYLIST_PAGE; page++) {
//             JSONObject json = playlistDetailPcPage(playlistId, page * SEARCH_PAGE_SIZE, SEARCH_PAGE_SIZE);
//             if (json == null) {
//                 break;
//             }
//             JSONObject playlistNode = firstJson(json, "playlist", "playlist_info", "playlistInfo");
//             if (playlistNode != null && playlist == null) {
//                 playlist = playlistNode;
//                 totalTracks = (int) playlistNode.getLongValue("count_tracks", 0L);
//             }
//             JSONArray resources = json.getJSONArray("media_resources");
//             if (resources == null || resources.isEmpty()) {
//                 break;
//             }
//             int added = 0;
//             for (int i = 0; i < resources.size(); i++) {
//                 JSONObject track = unwrapTrack(resources.getJSONObject(i));
//                 if (track == null) {
//                     continue;
//                 }
//                 String trackId = QishuiRequestUtil.getString(track, "id");
//                 if (StringUtils.isNotBlank(trackId) && !seenTrackIds.add(trackId)) {
//                     continue;
//                 }
//                 trackNodes.add(track);
//                 added++;
//             }
//             //整页都是已见过的曲目说明分页没有推进，直接结束，避免死循环
//             if (added == 0) {
//                 break;
//             }
//             if (totalTracks > 0 && trackNodes.size() >= totalTracks) {
//                 break;
//             }
//         }

//         //PC 分页失败时退回 POST /luna/playlist/detail（老接口，单页返回）
//         if (trackNodes.isEmpty()) {
//             JSONObject json = playlistDetail(playlistId);
//             if (json == null) {
//                 return null;
//             }
//             if (playlist == null) {
//                 playlist = firstJson(json, "playlist", "playlist_info");
//             }
//             JSONArray resources = json.getJSONArray("media_resources");
//             if (resources != null) {
//                 for (int i = 0; i < resources.size(); i++) {
//                     JSONObject track = unwrapTrack(resources.getJSONObject(i));
//                     if (track != null) {
//                         trackNodes.add(track);
//                     }
//                 }
//             }
//         }
//         if (playlist == null && trackNodes.isEmpty()) {
//             return null;
//         }

//         Album album = emptyAlbum(playlistId);
//         if (playlist != null) {
//             album.setAlbumId(QishuiRequestUtil.firstNonBlank(
//                     QishuiRequestUtil.getString(playlist, "id"), playlistId));
//             album.setAlbumName(QishuiRequestUtil.firstNonBlank(
//                     playlist.getString("title"), playlist.getString("name"), "未知专辑"));
//             album.setAlbumImg(QishuiRequestUtil.parsePlaylistCover(playlist));
//             album.setAlbumDescribe(QishuiRequestUtil.firstNonBlank(
//                     playlist.getString("description"), playlist.getString("intro")));
//             album.setAlbumTime(releaseDate(playlist));
//             album.setDataInfo(playlist);
//         }
//         List<Music> musics = new ArrayList<>();
//         for (JSONObject track : trackNodes) {
//             Music music = trackToMusic(track, null);
//             if (music != null) {
//                 musics.add(music);
//             }
//         }
//         album.setMusics(musics);
//         if (!musics.isEmpty()) {
//             if (StringUtils.isBlank(album.getAlbumImg())) {
//                 album.setAlbumImg(musics.get(0).getMusicImage());
//             }
//             if (StringUtils.isBlank(album.getAlbumArtist())) {
//                 album.setAlbumArtist(String.join(",", musics.get(0).getMusicArtists()));
//             }
//         }
//         return album;
//     }

//     /**
//      * 歌单详情（PC GET 版，cursor 分页）
//      *
//      * @param playlistId 歌单 id
//      * @param cursor     偏移量
//      * @param count      每页条数
//      */
//     private JSONObject playlistDetailPcPage(String playlistId, int cursor, int count) {
//         if (StringUtils.isBlank(config.getPlaylistDetailPcUrl())) {
//             return null;
//         }
//         Map<String, String> query = new LinkedHashMap<>(8);
//         query.put("playlist_id", playlistId);
//         query.put("cursor", String.valueOf(cursor));
//         query.put("cnt", String.valueOf(count));
//         query.put("aid", config.getAid());
//         query.put("device_platform", "web");
//         query.put("channel", "pc_web");
//         return QishuiRequestUtil.get(config, config.getPlaylistDetailPcUrl(), query);
//     }

//     /**
//      * 分享页 albumList → Album 列表（不含曲目）
//      */
//     private List<Album> albumListToAlbums(JSONArray albumList, String defaultArtist) {
//         List<Album> albums = new ArrayList<>();
//         if (albumList == null) {
//             return albums;
//         }
//         for (int i = 0; i < albumList.size(); i++) {
//             JSONObject node = albumList.getJSONObject(i);
//             if (node == null) {
//                 continue;
//             }
//             Album album = new Album();
//             album.setAlbumId(QishuiRequestUtil.getString(node, "id"));
//             album.setAlbumName(QishuiRequestUtil.firstNonBlank(
//                     node.getString("name"), node.getString("title")));
//             List<String> artists = QishuiRequestUtil.artistNames(node.getJSONArray("artists"));
//             album.setAlbumArtist(artists.isEmpty() ? defaultArtist : String.join(",", artists));
//             album.setAlbumImg(QishuiRequestUtil.parseCover(node));
//             album.setAlbumTime(releaseDate(node));
//             album.setAlbumDescribe(QishuiRequestUtil.firstNonBlank(
//                     node.getString("description"), node.getString("intro")));
//             album.setDataInfo(node);
//             albums.add(album);
//         }
//         return albums;
//     }

//     /**
//      * 免登录 H5 详情 → Music
//      */
//     private Music h5ToMusic(JSONObject h5, String fallbackTrackId) {
//         if (h5 == null) {
//             return null;
//         }
//         JSONObject seo = firstJson(h5, "seo_track", "seoTrack");
//         JSONObject track = seo == null ? null : seo.getJSONObject("track");
//         if (track == null) {
//             track = h5.getJSONObject("track");
//         }
//         if (track == null) {
//             return null;
//         }
//         Music music = trackToMusic(track, fallbackTrackId);
//         if (music == null) {
//             return null;
//         }
//         //歌词
//         JSONObject lyric = h5.getJSONObject("lyric");
//         if (lyric != null) {
//             String content = QishuiRequestUtil.firstNonBlank(
//                     lyric.getString("content"), lyric.getString("lyric"));
//             if (StringUtils.isNotBlank(content)) {
//                 music.setMusicLyric(QishuiLyricParser.toLrc(content));
//             }
//         }
//         //播放信息（免登录直链，可作为播放地址）
//         AudioPlayInfo playInfo = parseVideoModel(h5);
//         if (playInfo != null) {
//             if (StringUtils.isNotBlank(playInfo.getFormat())) {
//                 music.setMusicFormat(playInfo.getFormat());
//             }
//             music.setPlayUrl(playInfo.getUrl());
//         }
//         music.setDataInfo(track);
//         return music;
//     }

//     /**
//      * 分享页歌曲 → Music（H5 SEO 不可用时兜底）
//      */
//     private Music shareTrackToMusic(String trackId) {
//         JSONObject page = shareTrackPage(trackId);
//         if (page == null) {
//             return null;
//         }
//         JSONObject track = null;
//         JSONObject metaData = page.getJSONObject("metaData");
//         if (metaData != null) {
//             track = metaData.getJSONObject("trackInfo");
//         }
//         if (track == null) {
//             JSONObject audioOption = page.getJSONObject("audioWithLyricsOption");
//             if (audioOption != null) {
//                 track = audioOption.getJSONObject("trackInfo");
//             }
//         }
//         if (track == null) {
//             return null;
//         }
//         Music music = trackToMusic(track, trackId);
//         if (music == null) {
//             return null;
//         }
//         String lyric = shareTrackLyric(trackId);
//         if (StringUtils.isNotBlank(lyric)) {
//             music.setMusicLyric(lyric);
//         }
//         return music;
//     }

//     /**
//      * 分享页歌词（audioWithLyricsOption.lyrics.sentences）
//      */
//     private String shareTrackLyric(String trackId) {
//         JSONObject page = shareTrackPage(trackId);
//         if (page == null) {
//             return "";
//         }
//         JSONObject audioOption = page.getJSONObject("audioWithLyricsOption");
//         if (audioOption == null) {
//             return "";
//         }
//         JSONObject lyrics = audioOption.getJSONObject("lyrics");
//         if (lyrics == null) {
//             return "";
//         }
//         JSONArray sentences = lyrics.getJSONArray("sentences");
//         if (sentences == null || sentences.isEmpty()) {
//             return "";
//         }
//         StringBuilder builder = new StringBuilder();
//         for (int i = 0; i < sentences.size(); i++) {
//             JSONObject sentence = sentences.getJSONObject(i);
//             if (sentence == null) {
//                 continue;
//             }
//             long startMs = sentence.getLongValue("startMs", 0L);
//             String text = sentenceText(sentence);
//             if (StringUtils.isBlank(text)) {
//                 continue;
//             }
//             builder.append('[').append(QishuiLyricParser.formatMs(startMs)).append(']')
//                     .append(text).append('\n');
//         }
//         return builder.toString();
//     }

//     /**
//      * 分享页歌词句子的可见文本（words[].text 拼接）
//      */
//     private String sentenceText(JSONObject sentence) {
//         JSONArray words = sentence.getJSONArray("words");
//         if (words == null) {
//             return QishuiRequestUtil.firstNonBlank(sentence.getString("text"));
//         }
//         StringBuilder builder = new StringBuilder();
//         for (int i = 0; i < words.size(); i++) {
//             JSONObject word = words.getJSONObject(i);
//             if (word != null) {
//                 builder.append(QishuiRequestUtil.firstNonBlank(word.getString("text")));
//             }
//         }
//         return builder.toString();
//     }

//     /**
//      * track 节点 → Music（保证下游依赖的字段全部非空）
//      */
//     private Music trackToMusic(JSONObject track, String fallbackId) {
//         if (track == null) {
//             return null;
//         }
//         String id = QishuiRequestUtil.firstNonBlank(QishuiRequestUtil.getString(track, "id"), fallbackId);
//         if (StringUtils.isBlank(id)) {
//             return null;
//         }
//         Music music = new Music();
//         music.setId(id);
//         music.setSearchMusicId(id);
//         music.setMusicName(QishuiRequestUtil.firstNonBlank(trackName(track), "未知歌曲"));

//         List<String> artistNames = QishuiRequestUtil.artistNames(track.getJSONArray("artists"));
//         if (artistNames.isEmpty()) {
//             artistNames = new ArrayList<>(Collections.singletonList("未知歌手"));
//         }
//         List<String> artistIds = QishuiRequestUtil.artistIds(track.getJSONArray("artists"));
//         if (artistIds.isEmpty()) {
//             artistIds = new ArrayList<>(Collections.singletonList(id));
//         }
//         music.setMusicArtists(artistNames);
//         music.setArtistsIds(artistIds);

//         JSONObject album = track.getJSONObject("album");
//         String albumName = album == null ? "" : QishuiRequestUtil.firstNonBlank(
//                 album.getString("name"), album.getString("title"));
//         music.setMusicAlbum(StringUtils.isBlank(albumName) ? "未知专辑" : albumName);
//         String albumId = album == null ? "" : QishuiRequestUtil.getString(album, "id");
//         music.setAlbumId(StringUtils.isBlank(albumId) ? FALLBACK_ALBUM_PREFIX + id : albumId);

//         music.setMusicImage(QishuiRequestUtil.parseCoverFromTrack(track));
//         music.setMusicDuration(trackDuration(track));
//         music.setMusicFormat("m4a");
//         List<PlugBrType> supported = supportedBrTypes(track);
//         music.setBits(supported);
//         music.setBit(supported.get(0).getBit());
//         music.setPlugName(PLUG_NAME);
//         music.setDataInfo(track);

//         Album albumObj = new Album();
//         albumObj.setAlbumId(music.getAlbumId());
//         albumObj.setAlbumName(music.getMusicAlbum());
//         albumObj.setAlbumArtist(artistNames.get(0));
//         albumObj.setAlbumArtistId(artistIds.get(0));
//         albumObj.setAlbumImg(music.getMusicImage());
//         albumObj.setAlbumTime(album == null ? "" : releaseDate(album));
//         music.setAlbum(albumObj);
//         return music;
//     }

//     /**
//      * 解析 track_player.video_model（JSON 字符串）中的首条播放信息
//      */
//     private AudioPlayInfo parseVideoModel(JSONObject h5) {
//         if (h5 == null) {
//             return null;
//         }
//         JSONObject trackPlayer = firstJson(h5, "track_player", "trackPlayer");
//         if (trackPlayer == null) {
//             return null;
//         }
//         String videoModel = QishuiRequestUtil.firstNonBlank(
//                 trackPlayer.getString("video_model"), trackPlayer.getString("videoModel"));
//         if (StringUtils.isBlank(videoModel)) {
//             return null;
//         }
//         JSONObject model;
//         try {
//             model = JSONObject.parseObject(videoModel);
//         } catch (Exception e) {
//             log.warn("汽水音乐 video_model 解析失败: {}", e.getMessage());
//             return null;
//         }
//         JSONArray videoList = model.getJSONArray("video_list");
//         if (videoList == null || videoList.isEmpty()) {
//             return null;
//         }
//         JSONObject playInfo = videoList.getJSONObject(0);
//         if (playInfo == null) {
//             return null;
//         }
//         AudioPlayInfo info = new AudioPlayInfo();
//         info.setUrl(QishuiRequestUtil.firstNonBlank(
//                 playInfo.getString("main_url"), playInfo.getString("backup_url"),
//                 playInfo.getString("mainUrl"), playInfo.getString("backupUrl")));
//         info.setFormat(QishuiRequestUtil.firstNonBlank(
//                 playInfo.getString("format"), playInfo.getString("codec_type"),
//                 playInfo.getString("codecType")));
//         info.setBitrate(playInfo.getLongValue("bitrate", playInfo.getLongValue("Bitrate", 0L)));
//         info.setSize(playInfo.getLongValue("size", playInfo.getLongValue("Size", 0L)));
//         return info;
//     }

//     /**
//      * 曲目总时长（毫秒）
//      */
//     private long trackDurationMs(JSONObject h5) {
//         if (h5 == null) {
//             return 0L;
//         }
//         JSONObject seo = firstJson(h5, "seo_track", "seoTrack");
//         JSONObject track = seo == null ? null : seo.getJSONObject("track");
//         if (track == null) {
//             track = h5.getJSONObject("track");
//         }
//         return trackDuration(track);
//     }

//     /**
//      * track.duration（毫秒；兼容秒为单位的脏数据）
//      */
//     private long trackDuration(JSONObject track) {
//         if (track == null) {
//             return 0L;
//         }
//         long duration = track.getLongValue("duration", track.getLongValue("duration_ms", 0L));
//         return duration > 0 && duration < 10000 ? duration * 1000 : duration;
//     }

//     /**
//      * 曲目支持的档位（优先 track.bit_rates，其次 preview.bit_rates）
//      */
//     private List<PlugBrType> supportedBrTypes(JSONObject track) {
//         List<PlugBrType> tiers = new ArrayList<>();
//         JSONArray bitRates = track == null ? null : track.getJSONArray("bit_rates");
//         if (bitRates == null || bitRates.isEmpty()) {
//             JSONObject preview = track == null ? null : track.getJSONObject("preview");
//             if (preview != null) {
//                 bitRates = preview.getJSONArray("bit_rates");
//             }
//         }
//         if (bitRates != null) {
//             for (int i = 0; i < bitRates.size(); i++) {
//                 JSONObject item = bitRates.getJSONObject(i);
//                 if (item == null) {
//                     continue;
//                 }
//                 PlugBrType tier = tierByQuality(item.getString("quality"));
//                 if (tier != null && !tiers.contains(tier)) {
//                     tiers.add(tier);
//                 }
//             }
//         }
//         if (tiers.isEmpty()) {
//             return QISHUI_BR_TYPES;
//         }
//         //320 MP3 为本地转码档位（由无损/最高档 AAC 转出），任何曲目都可选
//         if (!tiers.contains(PlugBrType.QISHUI_MP3_320)) {
//             tiers.add(PlugBrType.QISHUI_MP3_320);
//         }
//         tiers.sort(Comparator.comparing(PlugBrType::getBit));
//         return tiers;
//     }

//     /**
//      * 汽水 quality 字符串 → 音质档位
//      */
//     private PlugBrType tierByQuality(String quality) {
//         if (StringUtils.isBlank(quality)) {
//             return null;
//         }
//         switch (quality.trim().toLowerCase()) {
//             case "medium":
//                 return PlugBrType.QISHUI_M4A_128;
//             case "higher":
//                 return PlugBrType.QISHUI_M4A_192;
//             case "highest":
//                 return PlugBrType.QISHUI_M4A_320;
//             case "lossless":
//             case "hi_res":
//             case "hires":
//                 return PlugBrType.QISHUI_FLAC_2000;
//             default:
//                 //spatial（空间音频）等特殊档位暂不单独暴露
//                 return null;
//         }
//     }

//     /**
//      * 判断音源是否无损（优先看格式与 quality 声明，其次按码率兜底）
//      */
//     private boolean isLosslessAudio(String format, String quality, long rawBitrate) {
//         String normalizedFormat = format == null ? "" : format.toLowerCase();
//         if (normalizedFormat.contains("flac") || normalizedFormat.contains("alac")
//                 || normalizedFormat.contains("ape") || normalizedFormat.contains("wav")) {
//             return true;
//         }
//         if (normalizedFormat.contains("aac") || normalizedFormat.contains("m4a")
//                 || normalizedFormat.contains("mp3")) {
//             return false;
//         }
//         String normalizedQuality = quality == null ? "" : quality.toLowerCase();
//         if (normalizedQuality.contains("lossless") || normalizedQuality.contains("hi_res")
//                 || normalizedQuality.contains("hires")) {
//             return true;
//         }
//         //汽水实测：highest（极高）约 260kbps，lossless（无损）约 806kbps
//         return toKbps(rawBitrate) >= 500L;
//     }

//     /**
//      * 汽水返回的码率单位是 bps（例如无损为 805621），统一换算成 kbps
//      */
//     private long toKbps(long rawBitrate) {
//         if (rawBitrate <= 0) {
//             return 0L;
//         }
//         return rawBitrate > 10000L ? rawBitrate / 1000L : rawBitrate;
//     }

//     /**
//      * 码率（kbps）换算到档位序号（1~4），用于档位接近度计算
//      */
//     private int bitFromBitrate(long kbps) {
//         if (kbps <= 160) {
//             return 1;
//         }
//         if (kbps <= 220) {
//             return 2;
//         }
//         if (kbps <= 500) {
//             return 3;
//         }
//         return 4;
//     }

//     /**
//      * 码率（kbps）换算到现有音质档位（必须落在 Music.bit 白名单内）
//      */
//     private Integer bitFromBitrateValue(long kbps) {
//         if (kbps <= 160) {
//             return PlugBrType.QISHUI_M4A_128.getBit();
//         }
//         if (kbps <= 220) {
//             return PlugBrType.QISHUI_M4A_192.getBit();
//         }
//         if (kbps <= 500) {
//             return PlugBrType.QISHUI_M4A_320.getBit();
//         }
//         //lossless（约 806kbps）及以上；汽水当前没有更高的音质档位
//         return PlugBrType.QISHUI_FLAC_2000.getBit();
//     }

//     // ==================================================================== 内部：小工具

//     private String trackName(JSONObject track) {
//         if (track == null) {
//             return "";
//         }
//         return QishuiRequestUtil.firstNonBlank(
//                 track.getString("name"), track.getString("trackName"), track.getString("title"));
//     }

//     private String artistName(JSONObject artist) {
//         if (artist == null) {
//             return "";
//         }
//         String name = QishuiRequestUtil.firstNonBlank(
//                 artist.getString("name"),
//                 artist.getString("simple_display_name"),
//                 artist.getString("simpleDisplayName"),
//                 artist.getString("nickname"));
//         if (StringUtils.isNotBlank(name)) {
//             return name;
//         }
//         JSONObject userInfo = QishuiRequestUtil.firstUserInfo(artist);
//         if (userInfo != null) {
//             return QishuiRequestUtil.firstNonBlank(
//                     userInfo.getString("nickname"), userInfo.getString("name"));
//         }
//         return "";
//     }

//     private String artistId(JSONObject artist) {
//         if (artist == null) {
//             return "";
//         }
//         String id = QishuiRequestUtil.firstNonBlank(
//                 QishuiRequestUtil.getString(artist, "id"),
//                 QishuiRequestUtil.getString(artist, "artist_id"));
//         if (StringUtils.isNotBlank(id)) {
//             return id;
//         }
//         JSONObject userInfo = QishuiRequestUtil.firstUserInfo(artist);
//         if (userInfo != null) {
//             return QishuiRequestUtil.firstNonBlank(
//                     QishuiRequestUtil.getString(userInfo, "id"),
//                     QishuiRequestUtil.getString(userInfo, "uid"));
//         }
//         return "";
//     }

//     private JSONObject firstJson(JSONObject json, String... keys) {
//         if (json == null || keys == null) {
//             return null;
//         }
//         for (String key : keys) {
//             JSONObject value = json.getJSONObject(key);
//             if (value != null) {
//                 return value;
//             }
//         }
//         return null;
//     }

//     /**
//      * 发布时间（秒级时间戳）→ yyyy-MM-dd
//      * <p>
//      * 下载链路会按 "-" 拆分 albumTime 取年/月/日，因此这里统一成日期格式。
//      * </p>
//      */
//     private String releaseDate(JSONObject node) {
//         if (node == null) {
//             return "";
//         }
//         long timestamp = node.getLongValue("release_date",
//                 node.getLongValue("releaseDate", node.getLongValue("create_time", 0L)));
//         if (timestamp <= 0) {
//             return "";
//         }
//         try {
//             //兼容毫秒时间戳
//             long seconds = timestamp > 100000000000L ? timestamp / 1000 : timestamp;
//             LocalDate date = Instant.ofEpochSecond(seconds).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
//             return date.toString();
//         } catch (Exception e) {
//             return "";
//         }
//     }

//     private int resolvePageIndex(SearchKeyData searchKeyData) {
//         if (searchKeyData == null || searchKeyData.getPageIndex() == null || searchKeyData.getPageIndex() < 1) {
//             return 1;
//         }
//         return searchKeyData.getPageIndex();
//     }

//     /**
//      * 解析总数，缺失时退回当前页条数
//      */
//     private int resolveTotal(JSONObject json, int fallback) {
//         if (json == null) {
//             return fallback;
//         }
//         Integer total = json.getInteger("total");
//         if (total == null) {
//             total = json.getInteger("total_count");
//         }
//         if (total == null) {
//             total = json.getInteger("totalCount");
//         }
//         return total == null ? fallback : total;
//     }

//     /**
//      * 搜索日志（未登录时汽水 PC 搜索会返回 empty_search，这里给出明确提示）
//      */
//     private void logSearchResult(String type, String keyword, int size) {
//         if (size > 0) {
//             log.info("汽水音乐{}搜索完成，关键词={}，结果数={}", type, keyword, size);
//             return;
//         }
//         if (QishuiRequestUtil.hasLogin()) {
//             log.warn("汽水音乐{}搜索无结果，关键词={}", type, keyword);
//         } else {
//             log.warn("汽水音乐{}搜索无结果，关键词={}（汽水搜索接口需登录后可用）", type, keyword);
//         }
//     }

//     /**
//      * 空专辑兜底（保证下游不空指针）
//      */
//     private Album emptyAlbum(String albumId) {
//         Album album = new Album();
//         album.setAlbumId(StringUtils.isBlank(albumId) ? "" : albumId);
//         album.setAlbumName("未知专辑");
//         album.setAlbumArtist("未知歌手");
//         album.setAlbumImg("");
//         album.setAlbumTime("");
//         album.setMusics(new ArrayList<>());
//         return album;
//     }

//     /**
//      * 解析纯数字 id（兼容分享链接）
//      */
//     private String normalizeNumericId(String raw) {
//         if (StringUtils.isBlank(raw)) {
//             return "";
//         }
//         String value = raw.trim();
//         if (NUMERIC_ID_PATTERN.matcher(value).matches()) {
//             return value;
//         }
//         for (Pattern pattern : RESOURCE_ID_PARAMS) {
//             Matcher matcher = pattern.matcher(value);
//             if (matcher.find()) {
//                 return matcher.group(1);
//             }
//         }
//         Matcher longNumber = LONG_NUMBER_PATTERN.matcher(value);
//         return longNumber.find() ? longNumber.group(1) : "";
//     }

//     /**
//      * 解析曲目 id（兼容逗号拼接、分享链接）
//      */
//     private String normalizeTrackId(String raw) {
//         if (StringUtils.isBlank(raw)) {
//             return "";
//         }
//         String value = raw.contains(",") ? raw.split(",")[0].trim() : raw.trim();
//         if (NUMERIC_ID_PATTERN.matcher(value).matches()) {
//             return value;
//         }
//         Matcher trackParam = TRACK_ID_PARAM.matcher(value);
//         if (trackParam.find()) {
//             return trackParam.group(1);
//         }
//         Matcher pathTrack = PATH_TRACK_ID.matcher(value);
//         if (pathTrack.find()) {
//             return pathTrack.group(1);
//         }
//         return normalizeNumericId(value);
//     }

//     /**
//      * 播放信息
//      */
//     @Data
//     private static class AudioPlayInfo {
//         private String url;
//         private String format;
//         private long bitrate;
//         private long size;
//     }
// }
