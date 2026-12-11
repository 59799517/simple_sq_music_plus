//package com.sqmusicplus.v3.plug.qishui.hander;
//
//import com.alibaba.fastjson2.JSON;
//import com.alibaba.fastjson2.JSONArray;
//import com.alibaba.fastjson2.JSONObject;
//import com.alibaba.fastjson2.filter.SimplePropertyPreFilter;
//import com.sqmusicplus.v3.base.entity.DownloadInfo;
//import com.sqmusicplus.v3.base.enums.PlugBrType;
//import com.sqmusicplus.v3.base.enums.SetConfigEnum;
//import com.sqmusicplus.v3.config.SqConfigCache;
//import com.sqmusicplus.v3.download.vo.DownloadUrlResult;
//import com.sqmusicplus.v3.plug.base.hander.SearchHanderAbstract;
//import com.sqmusicplus.v3.plug.entity.Album;
//import com.sqmusicplus.v3.plug.entity.Artists;
//import com.sqmusicplus.v3.plug.entity.Music;
//import com.sqmusicplus.v3.plug.entity.PlugSearchAlbumResult;
//import com.sqmusicplus.v3.plug.entity.PlugSearchArtistResult;
//import com.sqmusicplus.v3.plug.entity.PlugSearchMusicResult;
//import com.sqmusicplus.v3.plug.entity.PlugSearchResult;
//import com.sqmusicplus.v3.plug.entity.SearchKeyData;
//import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
//import com.sqmusicplus.v3.plug.qishui.entity.QishuiQr;
//import com.sqmusicplus.v3.plug.qishui.entity.QishuiQrEventResult;
//import com.sqmusicplus.v3.plug.qishui.entity.QishuiSession;
//import com.sqmusicplus.v3.plug.qishui.enums.QishuiQrStatus;
//import com.sqmusicplus.v3.plug.qishui.util.QishuiLyricParser;
//import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
//import com.sqmusicplus.v3.plug.qishui.util.QishuiSpadeDecryptor;
//import com.sqmusicplus.v3.utils.StringUtils;
//import lombok.Data;
//import lombok.extern.slf4j.Slf4j;
//import org.springframework.beans.factory.annotation.Autowired;
//import org.springframework.beans.factory.annotation.Qualifier;
//import org.springframework.stereotype.Service;
//
//import java.net.URLDecoder;
//import java.util.ArrayList;
//import java.util.Collections;
//import java.util.Comparator;
//import java.util.HashMap;
//import java.util.HashSet;
//import java.util.LinkedHashMap;
//import java.util.List;
//import java.util.Map;
//import java.util.Set;
//import java.util.concurrent.Callable;
//import java.util.concurrent.ExecutionException;
//import java.util.concurrent.ExecutorService;
//import java.util.concurrent.Future;
//
///**
// * @Classname QishuiHander
// * @Description 汽水音乐（Qishui / 抖音音乐 LunaPC）处理器
// * <p>
// * 基础 URL 与固定鉴权参数全部来自 application-qishui.yml（{@link QishuiConfig}）；
// * 所有网络请求统一走 {@link QishuiRequestUtil}（内部使用 OkHttpUtils）；
// * 二维码生成与轮询参考 QQHander + qishui-api；加密参数参考 musicdl。
// * </p>
// * @Version 1.0.0
// * @Date 2026/9/18
// * @Created by SQ
// */
//@Slf4j
//@Service("qishuiHander")
//public class QishuiHander extends SearchHanderAbstract {
//
//    /**
//     * 插件名称（与 PlugBrType.plugName 保持一致）
//     */
//    private static final String PLUG_NAME = "qishui";
//
//    /**
//     * 汽水音乐支持的音质档位（不可变常量，避免每次搜索重复创建）
//     */
//    private static final List<PlugBrType> QISHUI_BR_TYPES = List.of(
//            PlugBrType.QISHUI_M4A_128,
//            PlugBrType.QISHUI_M4A_192,
//            PlugBrType.QISHUI_M4A_320,
//            PlugBrType.QISHUI_FLAC_2000);
//
//    /**
//     * 汽水搜索服务端固定每页 20 条（count 参数会被忽略），分页只能用 cursor 偏移
//     */
//    private static final int SEARCH_PAGE_SIZE = 20;
//
//    @Autowired
//    private QishuiConfig config;
//
//    @Autowired
//    @Qualifier("qishuiQrthreadPoolTaskExecutor")
//    private ExecutorService executorService;
//
//    /**
//     * 二维码检查线程
//     */
//    private Future<QishuiQrEventResult> qrCodeCheckFuture;
//
//    // ==================================================================== SearchHander 基础
//
//    @Override
//    public QishuiConfig getConfig() {
//        return config;
//    }
//
//    @Override
//    public String getPlugName() {
//        return PLUG_NAME;
//    }
//
//    @Override
//    public List<String> searchTip(String searchKey) {
//        List<String> tips = new ArrayList<>();
//        if (StringUtils.isBlank(searchKey)) {
//            return tips;
//        }
//        try {
//            JSONObject json = QishuiRequestUtil.get(config, config.getSearchTrackUrl(),
//                    buildSearchQuery(searchKey, 1));
//            for (JSONObject track : extractTracks(json)) {
//                String name = trackName(track);
//                if (StringUtils.isBlank(name)) {
//                    continue;
//                }
//                List<String> artists = QishuiRequestUtil.artistNames(track.getJSONArray("artists"));
//                tips.add(artists.isEmpty() ? name : name + " " + String.join(",", artists));
//            }
//        } catch (Exception e) {
//            log.error("汽水音乐搜索提示异常", e);
//        }
//        return tips;
//    }
//
//    @Override
//    public PlugSearchResult<PlugSearchMusicResult> querySongByName(SearchKeyData searchKeyData) {
//        PlugSearchResult<PlugSearchMusicResult> result = new PlugSearchResult<>();
//        List<PlugSearchMusicResult> records = new ArrayList<>();
//        int pageIndex = resolvePageIndex(searchKeyData);
//        result.setRecords(records);
//        result.setSearchIndex(pageIndex);
//        result.setSearchSize(SEARCH_PAGE_SIZE);
//        result.setSearchTotal(0);
//        result.setPlugName(PLUG_NAME);
//        if (searchKeyData == null || StringUtils.isBlank(searchKeyData.getSearchkey())) {
//            result.setSearchKeyWork("");
//            return result;
//        }
//        String keyword = searchKeyData.getSearchkey();
//        result.setSearchKeyWork(keyword);
//        JSONObject json = searchTrack(keyword, pageIndex, 0);
//        if (json != null) {
//            for (JSONObject track : extractTracks(json)) {
//                PlugSearchMusicResult item = trackToSearchMusic(track);
//                if (item != null) {
//                    records.add(item);
//                }
//            }
//            result.setSearchTotal(resolveTotal(json, records.size()));
//        }
//        return result;
//    }
//
//    @Override
//    public PlugSearchResult<PlugSearchArtistResult> queryArtistByName(SearchKeyData searchKeyData) {
//        PlugSearchResult<PlugSearchArtistResult> result = new PlugSearchResult<>();
//        List<PlugSearchArtistResult> records = new ArrayList<>();
//        int pageIndex = resolvePageIndex(searchKeyData);
//        result.setRecords(records);
//        result.setSearchIndex(pageIndex);
//        result.setSearchSize(SEARCH_PAGE_SIZE);
//        result.setSearchTotal(0);
//        result.setPlugName(PLUG_NAME);
//        if (searchKeyData == null || StringUtils.isBlank(searchKeyData.getSearchkey())) {
//            result.setSearchKeyWork("");
//            return result;
//        }
//        String keyword = searchKeyData.getSearchkey();
//        result.setSearchKeyWork(keyword);
//        List<JSONObject> artistNodes = extractEntities(searchArtists(keyword, pageIndex, 0), "artist", "user_info");
//        if (artistNodes.isEmpty()) {
//            //歌手搜索无结果时，退化为聚合搜索的歌手分组
//            artistNodes = extractEntities(searchMixed(keyword, pageIndex, 0), "artist", "user_info");
//        }
//        if (artistNodes.isEmpty()) {
//            //再退化为从单曲结果中提取歌手
//            artistNodes = collectArtistsFromTracks(searchTrack(keyword, pageIndex, 0));
//        }
//        Set<String> added = new HashSet<>();
//        for (JSONObject artist : artistNodes) {
//            String id = QishuiRequestUtil.firstNonBlank(
//                    QishuiRequestUtil.getString(artist, "id"),
//                    QishuiRequestUtil.getString(artist, "artist_id"));
//            String name = artistName(artist);
//            if (StringUtils.isBlank(id) && StringUtils.isBlank(name)) {
//                continue;
//            }
//            if (StringUtils.isNotBlank(id) && !added.add(id)) {
//                continue;
//            }
//            PlugSearchArtistResult item = new PlugSearchArtistResult();
//            item.setArtistid(id);
//            item.setArtistName(StringUtils.isBlank(name) ? "未知歌手" : name);
//            item.setPic(QishuiRequestUtil.parseArtistAvatar(artist));
//            item.setPlugName(PLUG_NAME);
//            item.setTotal(String.valueOf(records.size() + 1));
//            item.setDataInfo(artist);
//            records.add(item);
//        }
//        result.setSearchTotal(records.size());
//        return result;
//    }
//
//    @Override
//    public PlugSearchResult<PlugSearchAlbumResult> queryAlbumByName(SearchKeyData searchKeyData) {
//        PlugSearchResult<PlugSearchAlbumResult> result = new PlugSearchResult<>();
//        List<PlugSearchAlbumResult> records = new ArrayList<>();
//        int pageIndex = resolvePageIndex(searchKeyData);
//        result.setRecords(records);
//        result.setSearchIndex(pageIndex);
//        result.setSearchSize(SEARCH_PAGE_SIZE);
//        result.setSearchTotal(0);
//        result.setPlugName(PLUG_NAME);
//        if (searchKeyData == null || StringUtils.isBlank(searchKeyData.getSearchkey())) {
//            result.setSearchKeyWork("");
//            return result;
//        }
//        String keyword = searchKeyData.getSearchkey();
//        result.setSearchKeyWork(keyword);
//        List<JSONObject> playlistNodes = extractEntities(searchAlbums(keyword, pageIndex, 0), "album", "playlist");
//        if (playlistNodes.isEmpty()) {
//            playlistNodes = extractEntities(searchMixed(keyword, pageIndex, 0), "album", "playlist");
//        }
//        if (playlistNodes.isEmpty()) {
//            playlistNodes = extractEntities(searchPlaylists(keyword, pageIndex, 0), "playlist", "album");
//        }
//        if (playlistNodes.isEmpty()) {
//            //退化为从单曲结果中提取专辑
//            playlistNodes = collectAlbumsFromTracks(searchTrack(keyword, pageIndex, 0));
//        }
//        for (JSONObject playlist : playlistNodes) {
//            PlugSearchAlbumResult item = playlistToSearchAlbum(playlist);
//            if (item != null) {
//                records.add(item);
//            }
//        }
//        result.setSearchTotal(records.size());
//        return result;
//    }
//
//    @Override
//    public Music querySongById(String SongId) {
//        if (StringUtils.isBlank(SongId)) {
//            return null;
//        }
//        String trackId = SongId.contains(",") ? SongId.split(",")[0].trim() : SongId.trim();
//        if (StringUtils.isBlank(trackId)) {
//            return null;
//        }
//        //优先免登录可用的 H5 SEO 接口（同时返回曲目与歌词）
//        Music music = h5ToMusic(getH5SeoTrack(trackId), trackId);
//        if (music != null) {
//            return music;
//        }
//        //兜底：PC track_v2
//        JSONObject trackJson = getTrackDetail(trackId);
//        if (trackJson != null) {
//            JSONObject track = unwrapTrackV2(trackJson);
//            if (track != null) {
//                return trackToMusic(track, trackId);
//            }
//        }
//        log.warn("汽水音乐未查询到歌曲详情，trackId={}", trackId);
//        return null;
//    }
//
//    @Override
//    public Music querySongById(DownloadInfo downloadInfo) {
//        if (downloadInfo == null) {
//            return null;
//        }
//        return querySongById(downloadInfo.getDownloadMusicId());
//    }
//
//    @Override
//    public Artists queryArtistById(String artistId) {
//        Artists artists = new Artists();
//        artists.setId(artistId);
//        artists.setMusicArtistsName("未知歌手");
//        artists.setMusicArtistsPhoto("");
//        artists.setAlbums(new ArrayList<>());
//        artists.setDataInfo(new JSONObject());
//        if (StringUtils.isBlank(artistId)) {
//            return artists;
//        }
//        try {
//            JSONObject json = searchMixed(artistId, 1, 20);
//            JSONObject matched = null;
//            for (JSONObject node : extractEntities(json, "artist", "user_info")) {
//                String id = QishuiRequestUtil.firstNonBlank(
//                        QishuiRequestUtil.getString(node, "id"),
//                        QishuiRequestUtil.getString(node, "artist_id"));
//                if (artistId.equals(id)) {
//                    matched = node;
//                    break;
//                }
//            }
//            if (matched == null) {
//                List<JSONObject> fromTracks = collectArtistsFromTracks(searchTrack(artistId, 1, 20));
//                for (JSONObject node : fromTracks) {
//                    if (artistId.equals(QishuiRequestUtil.getString(node, "id"))) {
//                        matched = node;
//                        break;
//                    }
//                }
//            }
//            if (matched != null) {
//                String name = artistName(matched);
//                if (StringUtils.isNotBlank(name)) {
//                    artists.setMusicArtistsName(name);
//                }
//                artists.setMusicArtistsPhoto(QishuiRequestUtil.parseArtistAvatar(matched));
//                artists.setDataInfo(matched);
//            }
//        } catch (Exception e) {
//            log.error("汽水音乐查询歌手信息异常，artistId={}", artistId, e);
//        }
//        return artists;
//    }
//
//    /**
//     * 查询专辑信息
//     * <p>
//     * 注意：下游（SearchHanderAbstract）会直接使用返回值，且不会判空，因此本方法永不返回 null。
//     * </p>
//     */
//    @Override
//    public Album queryAlbumById(String albumId) {
//        Album album = new Album();
//        album.setAlbumId(albumId);
//        album.setAlbumName("未知专辑");
//        album.setAlbumArtist("未知歌手");
//        album.setAlbumImg("");
//        album.setMusics(new ArrayList<>());
//        if (StringUtils.isBlank(albumId)) {
//            return album;
//        }
//        JSONObject body = new JSONObject();
//        body.put("playlist_id", albumId);
//        body.put("playlist_type", 0);
//        body.put("count", 200);
//        JSONObject json = QishuiRequestUtil.postJson(config, config.getPlaylistDetailUrl(), null, body);
//        if (json == null) {
//            return album;
//        }
//        JSONObject playlist = json.getJSONObject("playlist");
//        if (playlist != null) {
//            album.setAlbumId(QishuiRequestUtil.firstNonBlank(
//                    QishuiRequestUtil.getString(playlist, "id"), albumId));
//            album.setAlbumName(QishuiRequestUtil.firstNonBlank(
//                    playlist.getString("title"), playlist.getString("name"), "未知专辑"));
//            album.setAlbumDescribe(QishuiRequestUtil.firstNonBlank(
//                    playlist.getString("description"), playlist.getString("intro")));
//            album.setAlbumImg(QishuiRequestUtil.parsePlaylistCover(playlist));
//            album.setAlbumTime(QishuiRequestUtil.firstNonBlank(
//                    playlist.getString("release_date"), playlist.getString("releaseDate")));
//            album.setDataInfo(playlist);
//        }
//        List<Music> musics = new ArrayList<>();
//        JSONArray resources = json.getJSONArray("media_resources");
//        if (resources == null) {
//            resources = json.getJSONArray("mediaResources");
//        }
//        if (resources != null) {
//            for (int i = 0; i < resources.size(); i++) {
//                JSONObject track = unwrapTrack(resources.getJSONObject(i));
//                Music music = trackToMusic(track, null);
//                if (music != null) {
//                    musics.add(music);
//                }
//            }
//        }
//        album.setMusics(musics);
//        if (musics.isEmpty()) {
//            return album;
//        }
//        Music first = musics.get(0);
//        if (StringUtils.isBlank(album.getAlbumImg())) {
//            album.setAlbumImg(first.getMusicImage());
//        }
//        if (StringUtils.isBlank(album.getAlbumArtist())
//                && first.getMusicArtists() != null && !first.getMusicArtists().isEmpty()) {
//            album.setAlbumArtist(first.getMusicArtists().get(0));
//        }
//        return album;
//    }
//
//    @Override
//    public String queryLyric(String SongId) {
//        if (StringUtils.isBlank(SongId)) {
//            return "";
//        }
//        String trackId = SongId.contains(",") ? SongId.split(",")[0].trim() : SongId.trim();
//        JSONObject h5 = getH5SeoTrack(trackId);
//        if (h5 == null) {
//            return "";
//        }
//        JSONObject lyric = h5.getJSONObject("lyric");
//        if (lyric == null) {
//            return "";
//        }
//        String content = QishuiRequestUtil.firstNonBlank(lyric.getString("content"), lyric.getString("lyric"));
//        return QishuiLyricParser.toLrc(content);
//    }
//
//    @Override
//    public List<Album> getAlbumsByArtist(String artistId) {
//        List<Album> albums = new ArrayList<>();
//        if (StringUtils.isBlank(artistId)) {
//            return albums;
//        }
//        try {
//            String keyword = artistId;
//            Artists artist = queryArtistById(artistId);
//            if (artist != null && StringUtils.isNotBlank(artist.getMusicArtistsName())
//                    && !"未知歌手".equals(artist.getMusicArtistsName())) {
//                keyword = artist.getMusicArtistsName();
//            }
//            List<JSONObject> nodes = extractEntities(searchAlbums(keyword, 1, 0), "album", "playlist");
//            if (nodes.isEmpty()) {
//                nodes = extractEntities(searchMixed(keyword, 1, 0), "album", "playlist");
//            }
//            if (nodes.isEmpty()) {
//                nodes = extractEntities(searchPlaylists(keyword, 1, 0), "playlist", "album");
//            }
//            if (nodes.isEmpty()) {
//                nodes = collectAlbumsFromTracks(searchTrack(keyword, 1, 0));
//            }
//            for (JSONObject node : nodes) {
//                Album album = new Album();
//                album.setAlbumId(QishuiRequestUtil.getString(node, "id"));
//                album.setAlbumName(QishuiRequestUtil.firstNonBlank(
//                        node.getString("title"), node.getString("name")));
//                album.setAlbumArtist(artist == null ? "" : QishuiRequestUtil.firstNonBlank(
//                        artist.getMusicArtistsName(), ""));
//                album.setAlbumImg(QishuiRequestUtil.parsePlaylistCover(node));
//                album.setAlbumTime(QishuiRequestUtil.firstNonBlank(
//                        node.getString("release_date"), node.getString("releaseDate")));
//                album.setDataInfo(node);
//                albums.add(album);
//            }
//        } catch (Exception e) {
//            log.error("汽水音乐查询歌手专辑异常，artistId={}", artistId, e);
//        }
//        return albums;
//    }
//
//    @Override
//    public List<Music> getAlbumSongByAlbumsId(String albumsId) {
//        if (StringUtils.isBlank(albumsId)) {
//            return new ArrayList<>();
//        }
//        Album album = queryAlbumById(albumsId);
//        List<Music> musics = album.getMusics();
//        return musics == null ? new ArrayList<>() : musics;
//    }
//
//    // ==================================================================== 下载地址（双通道）
//
//    /**
//     * 获取下载地址
//     * <p>
//     * 双通道：
//     * <ol>
//     *     <li>VIP 加密音源（需登录且非试听档）：POST /luna/pc/track_v2 → track_player.url_player_info → Result.Data.PlayInfoList，
//     *         按 (Size, Bitrate) 降序取首个可播放项，otherData 携带 playAuth / hexKey / encrypted=true</li>
//     *     <li>免登录普通音质：GET /luna/h5/seo_track → track_player.video_model → video_list[0].main_url|backup_url，
//     *         otherData 携带 encrypted=false</li>
//     * </ol>
//     * 解密工具见 {@link com.sqmusicplus.v3.plug.qishui.util.QishuiAudioDecryptor}，本方法不负责落盘解密。
//     * </p>
//     */
//    @Override
//    public DownloadUrlResult getDownloadUrl(DownloadInfo downloadInfo) {
//        if (downloadInfo == null) {
//            return null;
//        }
//        String brTypeId = downloadInfo.getDownloadBrType();
//        PlugBrType plugBrType = PlugBrType.findById(brTypeId);
//        String musicId = downloadInfo.getDownloadMusicId();
//        if (StringUtils.isBlank(musicId)) {
//            return errorResult(brTypeId, "汽水音乐下载失败：歌曲id为空");
//        }
//        if (musicId.contains(",")) {
//            musicId = musicId.split(",")[0].trim();
//        }
//
//        //通道一：VIP 加密音源（需要登录态）
//        if (QishuiRequestUtil.hasLogin()) {
//            DownloadUrlResult vip = buildVipDownloadUrl(musicId, brTypeId, plugBrType);
//            if (vip != null && StringUtils.isNotBlank(vip.getUrl())) {
//                applyEffectiveBrType(downloadInfo, vip, brTypeId);
//                log.info("汽水音乐使用VIP加密音源，trackId={}，bitrate={}kbps", musicId,
//                        vip.getOtherData() == null ? "" : vip.getOtherData().get("bitrate"));
//                return vip;
//            }
//        }
//
//        //通道二：免登录普通音质
//        DownloadUrlResult normal = buildNormalDownloadUrl(musicId, brTypeId, plugBrType);
//        if (normal != null && StringUtils.isNotBlank(normal.getUrl())) {
//            applyEffectiveBrType(downloadInfo, normal, brTypeId);
//            log.info("汽水音乐使用免登录普通音质，trackId={}，bitrate={}kbps", musicId,
//                    normal.getOtherData() == null ? "" : normal.getOtherData().get("bitrate"));
//            return normal;
//        }
//
//        return errorResult(brTypeId, "汽水音乐未解析到可用音频地址");
//    }
//
//    /**
//     * 用实际音源的编码修正 {@link DownloadInfo} 的档位
//     * <p>
//     * 关键：下载落地时文件扩展名取自 {@code downloadInfo.getDownloadBrType()} 对应的
//     * {@link PlugBrType#getType()}（见 SearchHanderAbstract），因此当实际音源与请求档位
//     * 编码不一致时（例如请求无损但只拿到 m4a），必须回写档位，否则会生成「假 flac」文件。
//     * </p>
//     *
//     * @return 实际生效的档位
//     */
//    private PlugBrType applyEffectiveBrType(DownloadInfo downloadInfo, DownloadUrlResult result, String requestedId) {
//        PlugBrType effective = PlugBrType.findById(requestedId);
//        if (result.getOtherData() != null) {
//            String effectiveId = result.getOtherData().get("effectiveBrTypeId");
//            if (StringUtils.isNotBlank(effectiveId)) {
//                PlugBrType byId = PlugBrType.findById(effectiveId);
//                if (byId != null) {
//                    effective = byId;
//                }
//            }
//        }
//        if (effective == null) {
//            return null;
//        }
//        String originalId = downloadInfo.getDownloadBrType();
//        if (!effective.getId().equals(originalId)) {
//            log.warn("汽水音乐实际音源编码与请求档位不一致，已自动修正档位：{} -> {}（避免文件扩展名与内容不符）",
//                    originalId, effective.getId());
//            downloadInfo.setDownloadBrType(effective.getId());
//        }
//        result.setPlugBrTypeId(effective.getId());
//        result.setBit(String.valueOf(effective.getBit()));
//        return effective;
//    }
//
//    /**
//     * VIP 加密音源通道
//     */
//    private DownloadUrlResult buildVipDownloadUrl(String trackId, String brTypeId, PlugBrType plugBrType) {
//        JSONObject body = new JSONObject();
//        body.put("track_id", trackId);
//        body.put("media_type", "track");
//        body.put("queue_type", "search_one_track");
//        body.put("scene_name", "search");
//        JSONObject trackJson = QishuiRequestUtil.postJson(config, config.getTrackDetailUrl(), null, body);
//        if (trackJson == null) {
//            return null;
//        }
//        JSONObject trackPlayer = trackJson.getJSONObject("track_player");
//        if (trackPlayer == null) {
//            return null;
//        }
//        String urlPlayerInfo = QishuiRequestUtil.firstNonBlank(
//                trackPlayer.getString("url_player_info"), trackPlayer.getString("urlPlayerInfo"));
//        if (StringUtils.isBlank(urlPlayerInfo)) {
//            return null;
//        }
//        //url_player_info 是完整地址，直接请求，不再拼接 pcApi
//        JSONObject infoJson = QishuiRequestUtil.getAbsolute(config, urlPlayerInfo, null);
//        if (infoJson == null) {
//            return null;
//        }
//        JSONObject data = unwrapUrlPlayerData(infoJson);
//        if (data == null) {
//            return null;
//        }
//        JSONArray playInfoList = data.getJSONArray("PlayInfoList");
//        if (playInfoList == null) {
//            playInfoList = data.getJSONArray("playInfoList");
//        }
//        if (playInfoList == null || playInfoList.isEmpty()) {
//            return null;
//        }
//
//        //优先挑选与请求档位同编码族的音源，避免「请求 flac 却拿到 m4a」导致文件扩展名与内容不符
//        Boolean wantLossless = plugBrType == null ? null : "flac".equalsIgnoreCase(plugBrType.getType());
//        JSONObject best = null;
//        String bestUrl = "";
//        for (int pass = 0; pass < 2 && best == null; pass++) {
//            for (int i = 0; i < playInfoList.size(); i++) {
//                JSONObject item = playInfoList.getJSONObject(i);
//                if (item == null) {
//                    continue;
//                }
//                String url = QishuiRequestUtil.firstNonBlank(
//                        item.getString("MainPlayUrl"), item.getString("BackupPlayUrl"),
//                        item.getString("mainPlayUrl"), item.getString("backupPlayUrl"));
//                if (StringUtils.isBlank(url)) {
//                    continue;
//                }
//                if (pass == 0 && wantLossless != null && isLosslessAudio(item) != wantLossless) {
//                    continue;
//                }
//                if (best == null || compareAudio(item, best) > 0) {
//                    best = item;
//                    bestUrl = url;
//                }
//            }
//        }
//        if (best == null) {
//            return null;
//        }
//
//        String playAuth = QishuiRequestUtil.firstNonBlank(
//                best.getString("PlayAuth"), best.getString("playAuth"));
//        String spadeA = QishuiRequestUtil.firstNonBlank(
//                best.getString("SpadeA"), best.getString("spade_a"), best.getString("spadeA"));
//        String hexKey = QishuiSpadeDecryptor.extractKey(playAuth);
//        String format = QishuiRequestUtil.firstNonBlank(
//                best.getString("Format"), best.getString("format"),
//                best.getString("CodecType"), best.getString("codecType"));
//        long bitrate = bitrateOf(best);
//        //按实际音源编码修正音质档位，保证下游按 PlugBrType.type 生成的文件扩展名与内容一致
//        PlugBrType effective = resolveEffectiveBrType(plugBrType, isLosslessAudio(best), bitrate);
//
//        DownloadUrlResult result = new DownloadUrlResult();
//        result.setUrl(bestUrl);
//        result.setPlugBrTypeId(effective == null ? brTypeId : effective.getId());
//        result.setBit(effective == null ? "" : String.valueOf(effective.getBit()));
//        HashMap<String, String> otherData = new HashMap<>(10);
//        otherData.put("encrypted", "true");
//        otherData.put("playAuth", playAuth);
//        if (StringUtils.isNotBlank(spadeA)) {
//            otherData.put("spade_a", spadeA);
//        }
//        if (StringUtils.isNotBlank(hexKey)) {
//            otherData.put("hexKey", hexKey);
//        }
//        otherData.put("bitrate", String.valueOf(bitrate));
//        otherData.put("size", String.valueOf(sizeOf(best)));
//        otherData.put("format", format);
//        otherData.put("requestBrTypeId", brTypeId);
//        otherData.put("effectiveBrTypeId", effective == null ? brTypeId : effective.getId());
//        result.setOtherData(otherData);
//        return result;
//    }
//
//    /**
//     * 免登录普通音质通道
//     */
//    private DownloadUrlResult buildNormalDownloadUrl(String trackId, String brTypeId, PlugBrType plugBrType) {
//        JSONObject h5 = getH5SeoTrack(trackId);
//        if (h5 == null) {
//            return null;
//        }
//        AudioPlayInfo playInfo = parseVideoModel(h5);
//        if (playInfo == null || StringUtils.isBlank(playInfo.getUrl())) {
//            return null;
//        }
//        //video_model 里不带码率/格式信息，从直链 query（br=126&mime_type=audio_mp4）补齐
//        enrichFromUrl(playInfo, playInfo.getUrl());
//        //免登录直链为 m4a，若请求的是 flac 档需降级为 m4a 档，保证扩展名与内容一致
//        PlugBrType effective = resolveEffectiveBrType(plugBrType, false, playInfo.getBitrate());
//        DownloadUrlResult result = new DownloadUrlResult();
//        result.setUrl(playInfo.getUrl());
//        result.setPlugBrTypeId(effective == null ? brTypeId : effective.getId());
//        result.setBit(effective == null ? "" : String.valueOf(effective.getBit()));
//        HashMap<String, String> otherData = new HashMap<>(8);
//        otherData.put("encrypted", "false");
//        otherData.put("format", playInfo.getFormat());
//        otherData.put("bitrate", String.valueOf(playInfo.getBitrate()));
//        otherData.put("requestBrTypeId", brTypeId);
//        otherData.put("effectiveBrTypeId", effective == null ? brTypeId : effective.getId());
//
//        //免登录直链是「试听片段」，据 audition_info 标注出来，避免误以为是完整歌曲
//        long auditionDurationMs = auditionDurationMs(h5);
//        otherData.put("audition", String.valueOf(auditionDurationMs > 0));
//        if (auditionDurationMs > 0) {
//            otherData.put("auditionDurationMs", String.valueOf(auditionDurationMs));
//            log.warn("汽水音乐未登录：免登录直链为试听片段（约 {} 秒），完整歌曲需登录后走 VIP 加密音源",
//                    auditionDurationMs / 1000);
//        }
//        result.setOtherData(otherData);
//        return result;
//    }
//
//    /**
//     * 读取试听片段时长（毫秒），非试听返回 0
//     */
//    private long auditionDurationMs(JSONObject h5) {
//        if (h5 == null) {
//            return 0L;
//        }
//        JSONObject seo = h5.getJSONObject("seo_track");
//        if (seo == null) {
//            seo = h5.getJSONObject("seoTrack");
//        }
//        JSONObject track = seo == null ? h5.getJSONObject("track") : seo.getJSONObject("track");
//        if (track == null) {
//            return 0L;
//        }
//        JSONObject auditionInfo = track.getJSONObject("audition_info");
//        if (auditionInfo == null) {
//            auditionInfo = track.getJSONObject("auditionInfo");
//        }
//        return auditionInfo == null ? 0L : auditionInfo.getLongValue("duration_ms",
//                auditionInfo.getLongValue("durationMs", 0L));
//    }
//
//    /**
//     * 从汽水播放直链的 query 中补齐码率与格式
//     * <p>
//     * 形如：...&amp;br=126&amp;bt=126&amp;...&amp;mime_type=audio_mp4&amp;...
//     * </p>
//     */
//    private void enrichFromUrl(AudioPlayInfo info, String url) {
//        if (info == null || StringUtils.isBlank(url)) {
//            return;
//        }
//        int queryIndex = url.indexOf('?');
//        if (queryIndex < 0) {
//            return;
//        }
//        for (String pair : url.substring(queryIndex + 1).split("&")) {
//            int equalsIndex = pair.indexOf('=');
//            if (equalsIndex <= 0) {
//                continue;
//            }
//            String key = pair.substring(0, equalsIndex);
//            String value = pair.substring(equalsIndex + 1);
//            try {
//                if ("br".equals(key) && info.getBitrate() <= 0) {
//                    String digits = value.replaceAll("[^0-9]", "");
//                    if (StringUtils.isNotBlank(digits)) {
//                        info.setBitrate(Long.parseLong(digits));
//                    }
//                } else if (("mime_type".equals(key) || "format".equals(key))
//                        && StringUtils.isBlank(info.getFormat())) {
//                    String decoded = URLDecoder.decode(value, "UTF-8").toLowerCase();
//                    if (decoded.contains("mp4") || decoded.contains("m4a")) {
//                        info.setFormat("m4a");
//                    } else if (decoded.startsWith("audio_")) {
//                        info.setFormat(decoded.substring("audio_".length()));
//                    } else {
//                        info.setFormat(decoded);
//                    }
//                }
//            } catch (Exception ignored) {
//                //单个参数解析失败不影响整体
//            }
//        }
//    }
//
//    /**
//     * 按音源真实编码解析最终生效的音质档位
//     *
//     * @param requested 请求的档位，可为 null
//     * @param lossless  音源是否无损
//     * @param bitrate   音源码率
//     */
//    private PlugBrType resolveEffectiveBrType(PlugBrType requested, boolean lossless, long bitrate) {
//        String expectedType = lossless ? "flac" : "m4a";
//        if (requested != null && expectedType.equalsIgnoreCase(requested.getType())) {
//            return requested;
//        }
//        PlugBrType matched = PlugBrType.findByPlugNameAndBit(PLUG_NAME, bitFromBitrate(bitrate));
//        if (matched != null && expectedType.equalsIgnoreCase(matched.getType())) {
//            return matched;
//        }
//        return lossless ? PlugBrType.QISHUI_FLAC_2000 : PlugBrType.QISHUI_M4A_192;
//    }
//
//    /**
//     * 按汽水返回的 track.bit_rates[].quality 解析该曲目实际支持的档位
//     * <p>
//     * 汽水的 quality 取值：medium / higher / highest / lossless / spatial
//     * </p>
//     *
//     * @param track 曲目节点
//     * @return 支持的档位（升序）；无法解析时返回全部档位
//     */
//    private List<PlugBrType> brTypesFromBitRates(JSONObject track) {
//        List<PlugBrType> tiers = new ArrayList<>();
//        JSONArray bitRates = track == null ? null : track.getJSONArray("bit_rates");
//        if (bitRates != null) {
//            for (int i = 0; i < bitRates.size(); i++) {
//                JSONObject item = bitRates.getJSONObject(i);
//                if (item == null) {
//                    continue;
//                }
//                PlugBrType tier = tierByQuality(item.getString("quality"));
//                if (tier != null && !tiers.contains(tier)) {
//                    tiers.add(tier);
//                }
//            }
//        }
//        if (tiers.isEmpty()) {
//            return QISHUI_BR_TYPES;
//        }
//        tiers.sort(Comparator.comparing(PlugBrType::getBit));
//        return tiers;
//    }
//
//    /**
//     * 汽水 quality 字符串 → 音质档位
//     */
//    private PlugBrType tierByQuality(String quality) {
//        if (StringUtils.isBlank(quality)) {
//            return null;
//        }
//        switch (quality.trim().toLowerCase()) {
//            case "medium":
//                return PlugBrType.QISHUI_M4A_128;
//            case "higher":
//                return PlugBrType.QISHUI_M4A_192;
//            case "highest":
//                return PlugBrType.QISHUI_M4A_320;
//            case "lossless":
//                return PlugBrType.QISHUI_FLAC_2000;
//            default:
//                //spatial（空间音频）等特殊档位暂不单独暴露
//                return null;
//        }
//    }
//
//    /**
//     * 判断音源是否无损（优先看格式声明，其次按码率兜底）
//     */
//    private boolean isLosslessAudio(JSONObject item) {
//        if (item == null) {
//            return false;
//        }
//        String format = QishuiRequestUtil.firstNonBlank(
//                item.getString("Format"), item.getString("format"),
//                item.getString("CodecType"), item.getString("codecType"),
//                item.getString("FileExtension"), item.getString("fileExtension")).toLowerCase();
//        if (format.contains("flac") || format.contains("alac")
//                || format.contains("ape") || format.contains("wav")) {
//            return true;
//        }
//        if (format.contains("aac") || format.contains("m4a") || format.contains("mp3")) {
//            return false;
//        }
//        //汽水实测：highest(极高) 约 260kbps，lossless(无损) 约 806kbps
//        return bitrateOf(item) >= 500L;
//    }
//
//    /**
//     * 汽水返回的码率单位是 bps（例如无损为 805621），统一换算成 kbps
//     */
//    private long toKbps(long rawBitrate) {
//        if (rawBitrate <= 0) {
//            return 0L;
//        }
//        return rawBitrate > 10000L ? rawBitrate / 1000L : rawBitrate;
//    }
//
//    /**
//     * 音源码率（kbps）
//     */
//    private long bitrateOf(JSONObject item) {
//        if (item == null) {
//            return 0L;
//        }
//        return toKbps(item.getLongValue("Bitrate", item.getLongValue("bitrate", 0L)));
//    }
//
//    private long sizeOf(JSONObject item) {
//        return item == null ? 0L : item.getLongValue("Size", item.getLongValue("size", 0L));
//    }
//
//    /**
//     * 构造失败结果（带上错误信息，便于上层日志展示）
//     */
//    private DownloadUrlResult errorResult(String brTypeId, String errorMsg) {
//        DownloadUrlResult result = new DownloadUrlResult();
//        result.setPlugBrTypeId(brTypeId);
//        result.setErrorMsg(errorMsg);
//        log.warn(errorMsg);
//        return result;
//    }
//
//    // ==================================================================== 专辑/歌手批量下载
//
//    @Override
//    public ArrayList<DownloadInfo> downloadAlbum(String albumsId, PlugBrType brType, List<String> artists,
//                                                 Boolean isAudioBook, String albumName) {
//        ArrayList<DownloadInfo> downloadInfos = new ArrayList<>();
//        List<Music> musicList = getAlbumSongByAlbumsId(albumsId);
//        for (Music music : musicList) {
//            if (Boolean.TRUE.equals(isAudioBook)) {
//                music.setMusicAlbum(albumName);
//                music.setMusicArtists(artists);
//            }
//            DownloadInfo downloadInfo = super.musicToDownloadInfo(music, brType, isAudioBook);
//            downloadInfos.add(downloadInfo);
//        }
//        return downloadInfos;
//    }
//
//    @Override
//    public List<DownloadInfo> downloadArtistAllSong(String artistId, PlugBrType brType) {
//        List<DownloadInfo> downloadInfos = new ArrayList<>();
//        for (Album album : getAlbumsByArtist(artistId)) {
//            if (StringUtils.isBlank(album.getAlbumId())) {
//                continue;
//            }
//            List<String> artists = new ArrayList<>();
//            if (StringUtils.isNotBlank(album.getAlbumArtist())) {
//                artists.add(album.getAlbumArtist());
//            }
//            downloadInfos.addAll(downloadAlbum(album.getAlbumId(), brType, artists, false, album.getAlbumName()));
//        }
//        return downloadInfos;
//    }
//
//    @Override
//    public List<DownloadInfo> downloadArtistAllAlbum(String artistId, PlugBrType brType) {
//        List<DownloadInfo> downloadInfos = new ArrayList<>();
//        for (Album album : getAlbumsByArtist(artistId)) {
//            if (StringUtils.isBlank(album.getAlbumId())) {
//                continue;
//            }
//            List<String> artists = new ArrayList<>();
//            if (StringUtils.isNotBlank(album.getAlbumArtist())) {
//                artists.add(album.getAlbumArtist());
//            }
//            downloadInfos.addAll(downloadAlbum(album.getAlbumId(), brType, artists, false, album.getAlbumName()));
//        }
//        return downloadInfos;
//    }
//
//    // ==================================================================== 扫码登录
//
//    /**
//     * 获取登录二维码（并把二维码信息写入配置、异步启动扫码状态轮询）
//     *
//     * @return 二维码信息；失败返回 null
//     */
//    public QishuiQr getQrImage() {
//        QishuiQr qr = QishuiQrLoginHelp.getLoginQr(config);
//        if (qr == null) {
//            return null;
//        }
//        SimplePropertyPreFilter filter = new SimplePropertyPreFilter();
//        //base64Data 与 qrcode 内容重复，落库时排除以减少存储
//        filter.getExcludes().add("base64Data");
//        SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_QRCODE, JSON.toJSONString(qr, filter));
//        //异步监听扫码状态
//        syncCheckQrCodeStatus();
//        return qr;
//    }
//
//    /**
//     * 检查当前二维码的扫码状态
//     */
//    public QishuiQrEventResult checkQrCodeStatus() {
//        String configValue = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_QRCODE);
//        if (StringUtils.isBlank(configValue)) {
//            return new QishuiQrEventResult().setQrCodeLoginEvents(QishuiQrStatus.STOP);
//        }
//        QishuiQr qr;
//        try {
//            qr = JSONObject.parseObject(configValue, QishuiQr.class);
//        } catch (Exception e) {
//            log.error("汽水音乐二维码信息解析失败", e);
//            qr = null;
//        }
//        if (qr == null || StringUtils.isBlank(qr.getToken())) {
//            return new QishuiQrEventResult().setQrCodeLoginEvents(QishuiQrStatus.STOP);
//        }
//        QishuiQrEventResult result = QishuiQrLoginHelp.checkQrConnect(config, qr.getToken(), qr.getCookie());
//        result.setQishuiQr(qr);
//        return result;
//    }
//
//    /**
//     * 异步监听二维码的扫码状态（参考 QQHander：虚拟线程池 + Future 轮询 + 超时取消）
//     */
//    public void syncCheckQrCodeStatus() {
//        new Thread(() -> {
//            //关闭以前的全部任务
//            if (qrCodeCheckFuture != null && !qrCodeCheckFuture.isDone()) {
//                qrCodeCheckFuture.cancel(true);
//            }
//            long pollInterval = config.qrPollIntervalMsOrDefault();
//            long timeout = config.qrExpireSecondsOrDefault() * 1000L;
//            long startTime = System.currentTimeMillis();
//            Callable<QishuiQrEventResult> task = this::checkQrCodeStatus;
//            qrCodeCheckFuture = executorService.submit(task);
//            while (System.currentTimeMillis() - startTime < timeout) {
//                try {
//                    Thread.sleep(pollInterval);
//                } catch (InterruptedException e) {
//                    log.error("线程在等待汽水音乐二维码检查任务时被中断", e);
//                    Thread.currentThread().interrupt();
//                    break;
//                }
//                if (!qrCodeCheckFuture.isDone()) {
//                    continue;
//                }
//                try {
//                    QishuiQrEventResult result = qrCodeCheckFuture.get();
//                    QishuiQrStatus status = result == null ? null : result.getQrCodeLoginEvents();
//                    if (status == null) {
//                        //本次轮询失败，重新提交任务
//                        qrCodeCheckFuture = executorService.submit(task);
//                        continue;
//                    }
//                    if (status == QishuiQrStatus.CONFIRMED) {
//                        if (StringUtils.isNotBlank(result.getSessionid())) {
//                            saveSession(result.getSessionid(), result.getRawCookie());
//                            log.info("汽水音乐扫码登录成功");
//                            getUserInfo();
//                        }
//                        break;
//                    }
//                    if (status == QishuiQrStatus.EXPIRED || status == QishuiQrStatus.STOP) {
//                        log.warn("汽水音乐二维码检查终止：{}", status.getDescribe());
//                        break;
//                    }
//                    qrCodeCheckFuture = executorService.submit(task);
//                } catch (InterruptedException | ExecutionException e) {
//                    log.error("获取汽水音乐二维码检查任务结果时发生错误", e);
//                    Thread.currentThread().interrupt();
//                    break;
//                }
//            }
//            if (qrCodeCheckFuture != null && !qrCodeCheckFuture.isDone()) {
//                qrCodeCheckFuture.cancel(true);
//                log.warn("汽水音乐二维码检查任务在超时时间内未完成并已被取消");
//            }
//        }).start();
//    }
//
//    /**
//     * 保存登录态
//     */
//    public void saveSession(String sessionid, String rawCookie) {
//        if (StringUtils.isBlank(sessionid)) {
//            return;
//        }
//        SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_SESSIONID, sessionid);
//        if (StringUtils.isNotBlank(rawCookie)) {
//            SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_COOKIE, rawCookie);
//        }
//    }
//
//    /**
//     * 获取登录状态是否有效
//     */
//    public Boolean getLoginStatus() {
//        if (!QishuiRequestUtil.hasLogin()) {
//            return false;
//        }
//        return fetchMe() != null;
//    }
//
//    /**
//     * 获取并缓存当前用户信息
//     */
//    public QishuiSession getUserInfo() {
//        if (!QishuiRequestUtil.hasLogin()) {
//            return null;
//        }
//        JSONObject json = fetchMe();
//        if (json == null) {
//            return null;
//        }
//        QishuiSession session = new QishuiSession();
//        session.setSessionid(SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_SESSIONID));
//        session.setCookie(SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_COOKIE));
//        session.setLoginTime(System.currentTimeMillis());
//        JSONObject info = firstJson(json, "my_info", "myInfo", "user", "profile", "account");
//        if (info == null) {
//            info = json;
//        }
//        JSONObject base = firstJson(info, "user_info", "userInfo", "base_info", "baseInfo");
//        if (base == null) {
//            base = info;
//        }
//        session.setUserId(QishuiRequestUtil.firstNonBlank(
//                QishuiRequestUtil.getString(base, "id"),
//                QishuiRequestUtil.getString(base, "uid"),
//                QishuiRequestUtil.getString(base, "user_id"),
//                QishuiRequestUtil.getString(info, "id")));
//        session.setNickname(QishuiRequestUtil.firstNonBlank(
//                base.getString("nickname"), base.getString("name"), base.getString("nick_name"),
//                info.getString("nickname"), info.getString("name")));
//        session.setDouyinId(QishuiRequestUtil.firstNonBlank(
//                base.getString("douyin_id"), base.getString("douyinId"),
//                base.getString("unique_id"), base.getString("uniqueId")));
//        session.setAvatarUrl(QishuiRequestUtil.firstNonBlank(
//                QishuiRequestUtil.pickUrl(base.getJSONObject("avatar_thumb")),
//                QishuiRequestUtil.pickUrl(base.getJSONObject("avatar_larger")),
//                base.getString("avatar_url"), base.getString("avatarUrl")));
//        Boolean vip = base.getBoolean("is_vip");
//        if (vip == null) {
//            vip = base.getBoolean("isVip");
//        }
//        session.setVip(vip);
//        SqConfigCache.updateConfigToDb(SetConfigEnum.PLUG_QISHUI_USER_INFO, JSON.toJSONString(session));
//        log.info("汽水音乐当前登录用户：{}", session.getNickname());
//        return session;
//    }
//
//    /**
//     * 获取当前用户歌单（监听歌单数据源）
//     */
//    public List<JSONObject> getUserPlaylists() {
//        List<JSONObject> playlists = new ArrayList<>();
//        if (!QishuiRequestUtil.hasLogin()) {
//            return playlists;
//        }
//        Map<String, String> query = new LinkedHashMap<>(4);
//        query.put("aid", config.getAid());
//        query.put("iid", config.getIid());
//        query.put("version_code", config.getVersionCode());
//        JSONObject json = QishuiRequestUtil.get(config, config.getMyPlaylistUrl(), query);
//        if (json == null) {
//            return playlists;
//        }
//        JSONArray array = json.getJSONArray("playlists");
//        if (array == null) {
//            array = json.getJSONArray("playlist");
//        }
//        if (array == null) {
//            JSONObject data = json.getJSONObject("data");
//            if (data != null) {
//                array = data.getJSONArray("playlists");
//            }
//        }
//        if (array != null) {
//            for (int i = 0; i < array.size(); i++) {
//                JSONObject item = array.getJSONObject(i);
//                if (item != null) {
//                    playlists.add(item);
//                }
//            }
//        }
//        return playlists;
//    }
//
//    /**
//     * 获取当前用户收藏（混合内容，监听歌单数据源）
//     */
//    public List<JSONObject> getMyCollectionMixed() {
//        List<JSONObject> collections = new ArrayList<>();
//        if (!QishuiRequestUtil.hasLogin()) {
//            return collections;
//        }
//        Map<String, String> query = new LinkedHashMap<>(2);
//        query.put("aid", config.getAid());
//        JSONObject json = QishuiRequestUtil.get(config, config.getMyCollectionMixedUrl(), query);
//        if (json == null) {
//            return collections;
//        }
//        JSONArray array = json.getJSONArray("mixed_collections");
//        if (array == null) {
//            array = json.getJSONArray("mixedCollections");
//        }
//        if (array == null) {
//            JSONObject data = json.getJSONObject("data");
//            if (data != null) {
//                array = data.getJSONArray("mixed_collections");
//            }
//        }
//        if (array != null) {
//            for (int i = 0; i < array.size(); i++) {
//                JSONObject item = array.getJSONObject(i);
//                if (item != null) {
//                    collections.add(item);
//                }
//            }
//        }
//        return collections;
//    }
//
//    /**
//     * 插件初始化：校验登录态；开启「自动刷新登录信息」时顺带刷新用户信息
//     *
//     * @return 插件是否可用（未登录也返回 true，因为搜索与试听直链免登录可用）
//     */
//    public boolean initPlug() {
//        if (!QishuiRequestUtil.hasLogin()) {
//            log.info("汽水音乐未登录：支持搜索与免登录试听直链，VIP 音源不可用");
//            return true;
//        }
//        boolean online = Boolean.TRUE.equals(getLoginStatus());
//        if (!online) {
//            log.error("汽水音乐登录已失效，请重新扫码登录");
//            return false;
//        }
//        if (Boolean.parseBoolean(SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN))) {
//            getUserInfo();
//        }
//        log.info("汽水音乐登录态正常");
//        return true;
//    }
//
//    // ==================================================================== 内部：接口调用
//
//    /**
//     * 构造汽水搜索请求参数
//     * <p>
//     * 关键点（已实测）：
//     * <ul>
//     *     <li>关键词参数名是 <b>q</b>（不是 keywords），用错会返回 200 空响应</li>
//     *     <li>服务端固定每页 20 条，count 会被忽略，分页只能靠 cursor 偏移</li>
//     * </ul>
//     * </p>
//     *
//     * @param keyword   关键词
//     * @param pageIndex 页码（从 1 开始）
//     */
//    private Map<String, String> buildSearchQuery(String keyword, int pageIndex) {
//        Map<String, String> query = QishuiRequestUtil.pcQuery(config,
//                (long) (pageIndex - 1) * SEARCH_PAGE_SIZE, null);
//        query.put("q", keyword);
//        query.put("search_id", "");
//        query.put("search_method", "input");
//        query.put("debug_params", "");
//        query.put("from_search_id", "");
//        query.put("search_scene", "");
//        return query;
//    }
//
//    private JSONObject searchTrack(String keyword, int pageIndex, int pageSize) {
//        return QishuiRequestUtil.get(config, config.getSearchTrackUrl(), buildSearchQuery(keyword, pageIndex));
//    }
//
//    private JSONObject searchMixed(String keyword, int pageIndex, int pageSize) {
//        return QishuiRequestUtil.get(config, config.getSearchMixedUrl(), buildSearchQuery(keyword, pageIndex));
//    }
//
//    private JSONObject searchPlaylists(String keyword, int pageIndex, int pageSize) {
//        return QishuiRequestUtil.get(config, config.getSearchPlaylistUrl(), buildSearchQuery(keyword, pageIndex));
//    }
//
//    private JSONObject searchArtists(String keyword, int pageIndex, int pageSize) {
//        return QishuiRequestUtil.get(config, config.getSearchArtistUrl(), buildSearchQuery(keyword, pageIndex));
//    }
//
//    private JSONObject searchAlbums(String keyword, int pageIndex, int pageSize) {
//        return QishuiRequestUtil.get(config, config.getSearchAlbumUrl(), buildSearchQuery(keyword, pageIndex));
//    }
//
//    /**
//     * 免登录歌曲详情（含歌词）
//     */
//    private JSONObject getH5SeoTrack(String trackId) {
//        Map<String, String> query = new LinkedHashMap<>(2);
//        query.put("track_id", trackId);
//        query.put("device_platform", "web");
//        return QishuiRequestUtil.get(config, config.getH5SeoTrackUrl(), query);
//    }
//
//    /**
//     * PC 歌曲详情
//     */
//    private JSONObject getTrackDetail(String trackId) {
//        Map<String, String> query = new LinkedHashMap<>(2);
//        query.put("track_id", trackId);
//        query.put("media_type", "track");
//        return QishuiRequestUtil.get(config, config.getTrackDetailUrl(), query);
//    }
//
//    /**
//     * 当前用户信息
//     */
//    private JSONObject fetchMe() {
//        Map<String, String> query = new LinkedHashMap<>(1);
//        query.put("aid", config.getAid());
//        return QishuiRequestUtil.get(config, config.getMeUrl(), query);
//    }
//
//    // ==================================================================== 内部：响应解析
//
//    /**
//     * 从 search/track 响应中取出所有 track 节点
//     */
//    private List<JSONObject> extractTracks(JSONObject json) {
//        List<JSONObject> tracks = new ArrayList<>();
//        if (json == null) {
//            return tracks;
//        }
//        JSONArray groups = json.getJSONArray("result_groups");
//        if (groups == null) {
//            return tracks;
//        }
//        for (int i = 0; i < groups.size(); i++) {
//            JSONObject group = groups.getJSONObject(i);
//            if (group == null) {
//                continue;
//            }
//            JSONArray data = group.getJSONArray("data");
//            if (data == null) {
//                continue;
//            }
//            for (int j = 0; j < data.size(); j++) {
//                JSONObject track = unwrapTrack(data.getJSONObject(j));
//                if (track != null) {
//                    tracks.add(track);
//                }
//            }
//        }
//        return tracks;
//    }
//
//    /**
//     * 从 result_groups[].data[] 中取出指定实体（artist / playlist / album 等）
//     */
//    private List<JSONObject> extractEntities(JSONObject json, String... keys) {
//        List<JSONObject> nodes = new ArrayList<>();
//        if (json == null) {
//            return nodes;
//        }
//        JSONArray groups = json.getJSONArray("result_groups");
//        if (groups == null) {
//            return nodes;
//        }
//        for (int i = 0; i < groups.size(); i++) {
//            JSONObject group = groups.getJSONObject(i);
//            if (group == null) {
//                continue;
//            }
//            JSONArray data = group.getJSONArray("data");
//            if (data == null) {
//                continue;
//            }
//            for (int j = 0; j < data.size(); j++) {
//                JSONObject resource = data.getJSONObject(j);
//                if (resource == null) {
//                    continue;
//                }
//                JSONObject entity = resource.getJSONObject("entity");
//                JSONObject source = entity == null ? resource : entity;
//                for (String key : keys) {
//                    JSONObject node = source.getJSONObject(key);
//                    if (node == null && entity != null) {
//                        node = entity.getJSONObject(key);
//                    }
//                    if (node != null) {
//                        nodes.add(node);
//                        break;
//                    }
//                }
//            }
//        }
//        return nodes;
//    }
//
//    /**
//     * 从 track 资源中解出 track 节点（兼容 track_wrapper.track）
//     */
//    private JSONObject unwrapTrack(JSONObject resource) {
//        if (resource == null) {
//            return null;
//        }
//        JSONObject entity = resource.getJSONObject("entity");
//        JSONObject source = entity == null ? resource : entity;
//        JSONObject wrapper = source.getJSONObject("track_wrapper");
//        if (wrapper == null) {
//            wrapper = source.getJSONObject("trackWrapper");
//        }
//        JSONObject track = wrapper == null ? null : wrapper.getJSONObject("track");
//        if (track == null) {
//            track = source.getJSONObject("track");
//        }
//        if (track == null) {
//            track = resource.getJSONObject("track");
//        }
//        return track;
//    }
//
//    /**
//     * track_v2 响应中解出 track 节点
//     */
//    private JSONObject unwrapTrackV2(JSONObject json) {
//        if (json == null) {
//            return null;
//        }
//        JSONObject wrapper = json.getJSONObject("track_wrapper");
//        if (wrapper == null) {
//            wrapper = json.getJSONObject("trackWrapper");
//        }
//        JSONObject track = wrapper == null ? null : wrapper.getJSONObject("track");
//        if (track == null) {
//            track = json.getJSONObject("track");
//        }
//        if (track == null) {
//            JSONObject data = json.getJSONObject("data");
//            if (data != null) {
//                track = data.getJSONObject("track");
//            }
//        }
//        return track;
//    }
//
//    /**
//     * url_player_info 响应中解出 Data 节点（Result.Data）
//     */
//    private JSONObject unwrapUrlPlayerData(JSONObject json) {
//        if (json == null) {
//            return null;
//        }
//        JSONObject result = firstJson(json, "Result", "result");
//        JSONObject data = result == null ? null : firstJson(result, "Data", "data");
//        if (data == null) {
//            data = firstJson(json, "Data", "data");
//        }
//        return data;
//    }
//
//    /**
//     * 从 track 响应中收集歌手节点（去重）
//     */
//    private List<JSONObject> collectArtistsFromTracks(JSONObject json) {
//        List<JSONObject> nodes = new ArrayList<>();
//        Set<String> ids = new HashSet<>();
//        for (JSONObject track : extractTracks(json)) {
//            JSONArray artists = track.getJSONArray("artists");
//            if (artists == null) {
//                continue;
//            }
//            for (int i = 0; i < artists.size(); i++) {
//                JSONObject artist = artists.getJSONObject(i);
//                if (artist == null) {
//                    continue;
//                }
//                String id = QishuiRequestUtil.firstNonBlank(
//                        QishuiRequestUtil.getString(artist, "id"),
//                        QishuiRequestUtil.getString(artist, "artist_id"));
//                String name = artistName(artist);
//                String dedupKey = StringUtils.isNotBlank(id) ? id : name;
//                if (StringUtils.isBlank(dedupKey) || !ids.add(dedupKey)) {
//                    continue;
//                }
//                nodes.add(artist);
//            }
//        }
//        return nodes;
//    }
//
//    /**
//     * 从 track 响应中收集专辑节点（去重）
//     */
//    private List<JSONObject> collectAlbumsFromTracks(JSONObject json) {
//        List<JSONObject> nodes = new ArrayList<>();
//        Set<String> ids = new HashSet<>();
//        for (JSONObject track : extractTracks(json)) {
//            JSONObject album = track.getJSONObject("album");
//            if (album == null) {
//                continue;
//            }
//            String id = QishuiRequestUtil.getString(album, "id");
//            String name = QishuiRequestUtil.firstNonBlank(album.getString("name"), album.getString("title"));
//            String dedupKey = StringUtils.isNotBlank(id) ? id : name;
//            if (StringUtils.isBlank(dedupKey) || !ids.add(dedupKey)) {
//                continue;
//            }
//            nodes.add(album);
//        }
//        return nodes;
//    }
//
//    /**
//     * track → PlugSearchMusicResult
//     */
//    private PlugSearchMusicResult trackToSearchMusic(JSONObject track) {
//        if (track == null) {
//            return null;
//        }
//        String id = QishuiRequestUtil.getString(track, "id");
//        if (StringUtils.isBlank(id)) {
//            return null;
//        }
//        PlugSearchMusicResult item = new PlugSearchMusicResult();
//        item.setId(id);
//        item.setName(QishuiRequestUtil.firstNonBlank(trackName(track), "未知歌曲"));
//        item.setArtistName(QishuiRequestUtil.artistNames(track.getJSONArray("artists")));
//        item.setArtistids(QishuiRequestUtil.artistIds(track.getJSONArray("artists")));
//        JSONObject album = track.getJSONObject("album");
//        item.setAlbumName(album == null ? "" : QishuiRequestUtil.firstNonBlank(
//                album.getString("name"), album.getString("title")));
//        item.setAlbumid(album == null ? "" : QishuiRequestUtil.getString(album, "id"));
//        item.setPic(QishuiRequestUtil.parseCoverFromTrack(track));
//        item.setDuration(String.valueOf(track.getLongValue("duration", track.getLongValue("duration_ms", 0L))));
//        item.setPlugName(PLUG_NAME);
//        item.setBrTypes(brTypesFromBitRates(track));
//        item.setDataInfo(track);
//        return item;
//    }
//
//    /**
//     * playlist/album 节点 → PlugSearchAlbumResult
//     */
//    private PlugSearchAlbumResult playlistToSearchAlbum(JSONObject playlist) {
//        if (playlist == null) {
//            return null;
//        }
//        String id = QishuiRequestUtil.getString(playlist, "id");
//        String name = QishuiRequestUtil.firstNonBlank(
//                playlist.getString("title"), playlist.getString("name"));
//        if (StringUtils.isBlank(id) && StringUtils.isBlank(name)) {
//            return null;
//        }
//        PlugSearchAlbumResult item = new PlugSearchAlbumResult();
//        item.setAlbumid(id);
//        item.setAlbumName(StringUtils.isBlank(name) ? "未知专辑" : name);
//        item.setPic(QishuiRequestUtil.parsePlaylistCover(playlist));
//        String countTracks = QishuiRequestUtil.firstNonBlank(
//                QishuiRequestUtil.getString(playlist, "count_tracks"),
//                QishuiRequestUtil.getString(playlist, "track_count"));
//        item.setTotal(StringUtils.isBlank(countTracks) ? "0" : countTracks);
//        String artistName = "";
//        JSONObject creator = firstJson(playlist, "creator", "owner", "author");
//        if (creator != null) {
//            artistName = QishuiRequestUtil.firstNonBlank(
//                    creator.getString("nickname"), creator.getString("name"));
//        }
//        item.setArtistName(artistName);
//        item.setArtistid(creator == null ? "" : QishuiRequestUtil.getString(creator, "id"));
//        item.setPlugName(PLUG_NAME);
//        item.setDataInfo(playlist);
//        return item;
//    }
//
//    /**
//     * 免登录 H5 详情 → Music
//     */
//    private Music h5ToMusic(JSONObject h5, String fallbackTrackId) {
//        if (h5 == null) {
//            return null;
//        }
//        JSONObject seo = h5.getJSONObject("seo_track");
//        if (seo == null) {
//            seo = h5.getJSONObject("seoTrack");
//        }
//        JSONObject track = seo == null ? null : seo.getJSONObject("track");
//        if (track == null) {
//            track = h5.getJSONObject("track");
//        }
//        if (track == null) {
//            return null;
//        }
//        Music music = trackToMusic(track, fallbackTrackId);
//        if (music == null) {
//            return null;
//        }
//        //歌词
//        JSONObject lyric = h5.getJSONObject("lyric");
//        if (lyric != null) {
//            String content = QishuiRequestUtil.firstNonBlank(
//                    lyric.getString("content"), lyric.getString("lyric"));
//            if (StringUtils.isNotBlank(content)) {
//                music.setMusicLyric(QishuiLyricParser.toLrc(content));
//            }
//        }
//        //播放信息（用于推导码率/格式）
//        AudioPlayInfo playInfo = parseVideoModel(h5);
//        if (playInfo != null) {
//            if (StringUtils.isNotBlank(playInfo.getFormat())) {
//                music.setMusicFormat(playInfo.getFormat());
//            }
//            music.setBit(bitFromBitrate(playInfo.getBitrate()));
//        }
//        music.setDataInfo(h5);
//        return music;
//    }
//
//    /**
//     * track 节点 → Music（保证下游依赖的字段全部非空）
//     */
//    private Music trackToMusic(JSONObject track, String fallbackId) {
//        if (track == null) {
//            return null;
//        }
//        String id = QishuiRequestUtil.firstNonBlank(QishuiRequestUtil.getString(track, "id"), fallbackId);
//        if (StringUtils.isBlank(id)) {
//            return null;
//        }
//        Music music = new Music();
//        music.setId(id);
//        music.setSearchMusicId(id);
//        music.setMusicName(QishuiRequestUtil.firstNonBlank(trackName(track), "未知歌曲"));
//
//        List<String> artistNames = QishuiRequestUtil.artistNames(track.getJSONArray("artists"));
//        if (artistNames.isEmpty()) {
//            artistNames = new ArrayList<>(Collections.singletonList("未知歌手"));
//        }
//        List<String> artistIds = QishuiRequestUtil.artistIds(track.getJSONArray("artists"));
//        if (artistIds.isEmpty()) {
//            artistIds = new ArrayList<>(Collections.singletonList(id));
//        }
//        music.setMusicArtists(artistNames);
//        music.setArtistsIds(artistIds);
//
//        JSONObject album = track.getJSONObject("album");
//        String albumName = album == null ? "" : QishuiRequestUtil.firstNonBlank(
//                album.getString("name"), album.getString("title"));
//        music.setMusicAlbum(StringUtils.isBlank(albumName) ? "未知专辑" : albumName);
//        String albumId = album == null ? "" : QishuiRequestUtil.getString(album, "id");
//        music.setAlbumId(StringUtils.isBlank(albumId) ? "qishui_album_" + id : albumId);
//
//        music.setMusicImage(QishuiRequestUtil.parseCoverFromTrack(track));
//        music.setMusicDuration(track.getLongValue("duration", track.getLongValue("duration_ms", 0L)));
//        music.setMusicFormat("m4a");
//        List<PlugBrType> supported = brTypesFromBitRates(track);
//        music.setBits(supported);
//        music.setBit(supported.get(0).getBit());
//        music.setPlugName(PLUG_NAME);
//        music.setDataInfo(track);
//
//        Album albumObj = new Album();
//        albumObj.setAlbumId(music.getAlbumId());
//        albumObj.setAlbumName(music.getMusicAlbum());
//        albumObj.setAlbumArtist(artistNames.get(0));
//        albumObj.setAlbumArtistId(artistIds.get(0));
//        albumObj.setAlbumImg(music.getMusicImage());
//        if (album != null) {
//            albumObj.setAlbumTime(QishuiRequestUtil.firstNonBlank(
//                    album.getString("release_date"), album.getString("releaseDate")));
//        }
//        music.setAlbum(albumObj);
//        return music;
//    }
//
//    /**
//     * 解析 track_player.video_model（JSON 字符串）中的首条播放信息
//     */
//    private AudioPlayInfo parseVideoModel(JSONObject h5) {
//        if (h5 == null) {
//            return null;
//        }
//        JSONObject trackPlayer = h5.getJSONObject("track_player");
//        if (trackPlayer == null) {
//            trackPlayer = h5.getJSONObject("trackPlayer");
//        }
//        if (trackPlayer == null) {
//            return null;
//        }
//        String videoModel = QishuiRequestUtil.firstNonBlank(
//                trackPlayer.getString("video_model"), trackPlayer.getString("videoModel"));
//        if (StringUtils.isBlank(videoModel)) {
//            return null;
//        }
//        JSONObject model;
//        try {
//            model = JSONObject.parseObject(videoModel);
//        } catch (Exception e) {
//            log.warn("汽水音乐 video_model 解析失败: {}", e.getMessage());
//            return null;
//        }
//        if (model == null) {
//            return null;
//        }
//        JSONArray videoList = model.getJSONArray("video_list");
//        if (videoList == null) {
//            videoList = model.getJSONArray("videoList");
//        }
//        if (videoList == null || videoList.isEmpty()) {
//            return null;
//        }
//        JSONObject playInfo = videoList.getJSONObject(0);
//        if (playInfo == null) {
//            return null;
//        }
//        AudioPlayInfo info = new AudioPlayInfo();
//        info.setUrl(QishuiRequestUtil.firstNonBlank(
//                playInfo.getString("main_url"), playInfo.getString("backup_url"),
//                playInfo.getString("mainUrl"), playInfo.getString("backupUrl")));
//        info.setFormat(QishuiRequestUtil.firstNonBlank(
//                playInfo.getString("format"), playInfo.getString("codec_type"),
//                playInfo.getString("codecType")));
//        info.setBitrate(playInfo.getLongValue("bitrate", playInfo.getLongValue("Bitrate", 0L)));
//        info.setSize(playInfo.getLongValue("size", playInfo.getLongValue("Size", 0L)));
//        return info;
//    }
//
//    /**
//     * 按 (Size, Bitrate) 比较音源质量（对齐 musicdl soda.py 的排序策略）
//     */
//    private int compareAudio(JSONObject a, JSONObject b) {
//        long sizeA = a.getLongValue("Size", a.getLongValue("size", 0L));
//        long sizeB = b.getLongValue("Size", b.getLongValue("size", 0L));
//        if (sizeA != sizeB) {
//            return Long.compare(sizeA, sizeB);
//        }
//        long bitrateA = a.getLongValue("Bitrate", a.getLongValue("bitrate", 0L));
//        long bitrateB = b.getLongValue("Bitrate", b.getLongValue("bitrate", 0L));
//        return Long.compare(bitrateA, bitrateB);
//    }
//
//    // ==================================================================== 内部：小工具
//
//    private String trackName(JSONObject track) {
//        if (track == null) {
//            return "";
//        }
//        return QishuiRequestUtil.firstNonBlank(track.getString("name"), track.getString("trackName"));
//    }
//
//    private String artistName(JSONObject artist) {
//        if (artist == null) {
//            return "";
//        }
//        String name = QishuiRequestUtil.firstNonBlank(
//                artist.getString("name"),
//                artist.getString("simple_display_name"),
//                artist.getString("simpleDisplayName"));
//        if (StringUtils.isNotBlank(name)) {
//            return name;
//        }
//        JSONObject userInfo = QishuiRequestUtil.firstUserInfo(artist);
//        if (userInfo != null) {
//            return QishuiRequestUtil.firstNonBlank(
//                    userInfo.getString("nickname"), userInfo.getString("name"));
//        }
//        return "";
//    }
//
//    private JSONObject firstJson(JSONObject json, String... keys) {
//        if (json == null || keys == null) {
//            return null;
//        }
//        for (String key : keys) {
//            JSONObject value = json.getJSONObject(key);
//            if (value != null) {
//                return value;
//            }
//        }
//        return null;
//    }
//
//    /**
//     * 码率（kbps）换算到 Music.bit 允许的取值集合
//     * <p>
//     * 汽水实测档位：medium≈66 / higher≈132 / highest≈260 / lossless≈806
//     * </p>
//     */
//    private Integer bitFromBitrate(long kbps) {
//        if (kbps <= 0 || kbps <= 160) {
//            //medium(66) / higher(132)
//            return PlugBrType.QISHUI_M4A_128.getBit();
//        }
//        if (kbps <= 400) {
//            //highest(260)
//            return PlugBrType.QISHUI_M4A_320.getBit();
//        }
//        //lossless(806) 及以上；汽水当前没有更高的音质档位
//        return PlugBrType.QISHUI_FLAC_2000.getBit();
//    }
//
//    private int resolvePageIndex(SearchKeyData searchKeyData) {
//        if (searchKeyData == null || searchKeyData.getPageIndex() == null || searchKeyData.getPageIndex() < 1) {
//            return 1;
//        }
//        return searchKeyData.getPageIndex();
//    }
//
//    /**
//     * 解析总数，缺失时退回当前页条数
//     */
//    private int resolveTotal(JSONObject json, int fallback) {
//        if (json == null) {
//            return fallback;
//        }
//        Integer total = json.getInteger("total");
//        if (total == null) {
//            total = json.getInteger("total_count");
//        }
//        if (total == null) {
//            total = json.getInteger("totalCount");
//        }
//        return total == null ? fallback : total;
//    }
//
//    /**
//     * 播放信息
//     */
//    @Data
//    private static class AudioPlayInfo {
//        private String url;
//        private String format;
//        private long bitrate;
//        private long size;
//    }
//}
