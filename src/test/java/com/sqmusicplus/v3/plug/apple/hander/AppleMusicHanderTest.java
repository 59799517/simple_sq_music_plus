package com.sqmusicplus.v3.plug.apple.hander;

import com.sqmusicplus.v3.base.entity.DownloadInfo;
import com.sqmusicplus.v3.base.entity.SqConfig;
import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.plug.entity.Album;
import com.sqmusicplus.v3.plug.entity.Artists;
import com.sqmusicplus.v3.plug.entity.Music;
import com.sqmusicplus.v3.plug.entity.PlugSearchAlbumResult;
import com.sqmusicplus.v3.plug.entity.PlugSearchArtistResult;
import com.sqmusicplus.v3.plug.entity.PlugSearchMusicResult;
import com.sqmusicplus.v3.plug.entity.PlugSearchResult;
import com.sqmusicplus.v3.plug.entity.SearchKeyData;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * @Classname AppleMusicHanderTest
 * @Description Apple Music 插件对外接口联调测试（不启动 Spring 容器，直接跑真实接口）
 * <p>
 * 只覆盖对外的 Apple Music API：搜索建议、单曲/歌手/专辑搜索、歌曲详情、歌手详情与专辑列表、
 * 专辑详情与曲目、歌词。登录/验证码/token 那些走 wrapper 数据卷的接口不在本次范围。
 * <p>
 * 插件配置全部走 {@link SqConfigCache} 的静态缓存，这里写死两项：
 * <ul>
 *     <li>plug.apple.storefront = cn（常量 {@link #STOREFRONT}）</li>
 *     <li>plug.apple.token = 常量 {@link #TOKEN} 里的固定 JWT</li>
 * </ul>
 * 其余配置（baseurl / mediausertoken / origin）留空，走 AppleMusicHander 里的默认值，
 * 也就是真实的 {@code https://api.music.apple.com} + {@code Origin: https://music.apple.com}。
 * <p>
 * 每一步都会打印请求的 httpCode（正常全是 200），任何一步报错都不中断后续步骤，最后输出统计。
 * 已知例外：歌词 {@code /songs/{id}/syllable-lyrics} 是受保护资源，要求
 * {@code Authorization}（开发者 token）+ {@code Media-User-Token}（登录账号的 music user token）同时存在，
 * 并且必须请求 {@code amp-api.music.apple.com}（{@code api.music.apple.com} 下即使两个 token 都齐也固定 400）。
 * {@link #MEDIA_USER_TOKEN} 留空时歌词按"跳过"处理；填了仍取不到则算失败。
 * <p>
 * 运行方式：直接执行 main 方法（本项目接口类测试统一 main 风格）。
 * </p>
 * @Version 1.0.0
 * @Date 2026/11/2
 * @Created by SQ
 */
@Slf4j
public class AppleMusicHanderTest {

    /**
     * 固定地区代码
     */
    private static final String STOREFRONT = "cn";

    /**
     * 固定 authorization token（约 1 小时过期，失效后换一个新的即可）
     */
    private static final String TOKEN = "eyJraWQiOiJOWktGRzJEUzBKIiwiYWxnIjoiRVMyNTYifQ.eyJpc3MiOiJVREsyOFNOMTBQIiwiaWF0IjoxNzkzNjg2NzQ4LCJleHAiOjE3OTYyNzg3NDgsImRzaWQiOiI4ODU1OTAxNDQiLCJtaWQiOiJXMjU5ZjU3QnNNQXE1cmVSMUhXaWV1RitLQUU9In0.0D2plvxA4XabrcxmD8BiPEAJYpDGs22Gv_8FXPgyCGjCUB6AKU7pWKa_BBVkeO9eatxn5V-L-Khj5qzdGYppYw";

    /**
     * 媒体用户 token（media-user-token / music user token），歌词接口必须带，留空则歌词必然 400
     * <p>取法：登录 Apple Music 网页版后，在开发者工具 Network 里随便点一个请求，复制请求头
     * {@code media-user-token} 的值；或者 wrapper 登录成功后 kvs 里那个长期 token。
     * 注意这个值不能是上面的 {@link #TOKEN}（开发者 token），两者不是一回事。</p>
     */
    private static final String MEDIA_USER_TOKEN = "ApqSRGjb+11ZwWMiTzUkcTHJtob9i2MOxl66WZLYPl7/ymmFbBL4N7TL1QjrYGc1oAdOPE4dRu/5IhVLHqdr27leMsJYKID98uDeVaEiWqxtpI4Jz35iaCiXZ3+vFh/emTy0F8EKqBW6plLbM5SrXe7ewoG1ElJB50B9/DzlBwrp1il2SUbuSgNVNwp50vFy+6OfXzonl0yZihJIOfqystx4u/3JoHJxXujqvltMUWlkbTcvsg==";

    /**
     * 搜索关键字
     */
    private static final String SEARCH_KEYWORD = "周杰伦";

    /**
     * 每页条数（接口上限 25，这里取小值减少音质解析耗时）
     */
    private static final int PAGE_SIZE = 3;

    /**
     * 已知的 apple 歌曲 id，用于「无搜索结果」时兜底测试详情链路（七里香，cn 区）
     */
    private static final String FALLBACK_SONG_ID = "536115195";

    /**
     * 是否测试专辑整轨下载列表构造（会逐首拉音质，比较慢，默认开）
     */
    private static final boolean TEST_DOWNLOAD_ALBUM = true;

    private static int passCount = 0;

    private static int failCount = 0;

    private static int skipCount = 0;

    public static void main(String[] args) {
        printBanner();
        initConfig();
        AppleMusicHander hander = new AppleMusicHander();

        // 步骤1：搜索建议（kinds=terms，取 results.suggestions[].displayTerm）
        runStep("搜索建议 searchTip", () -> stepSearchTip(hander));

        // 步骤2：按关键字搜索单曲
        String songId = runStep("单曲搜索 querySongByName", () -> stepSearchSong(hander), FALLBACK_SONG_ID);

        // 步骤3：批量查详情（include=albums,artists，不能再带 lyrics）
        runStep("批量详情 querySongByIds", () -> stepSongByIds(hander, songId));

        // 步骤4：单曲详情（含音质、标签、曲目序号）
        Music music = runStep("单曲详情 querySongById", () -> stepSongById(hander, songId), null);

        // 步骤5：歌词（接口要 lyrics 权限，没有就跳过）
        runStep("歌词 queryLyric", () -> stepLyric(hander, songId));

        // 步骤6：歌手搜索
        String artistId = runStep("歌手搜索 queryArtistByName", () -> stepSearchArtist(hander), null);

        // 步骤7：歌手详情
        if (StringUtils.isNotBlank(artistId)) {
            runStep("歌手详情 queryArtistById", () -> stepArtistById(hander, artistId));
        }

        // 步骤8：歌手名下的专辑列表（含 next 翻页）
        String albumIdFromArtist = runStep("歌手专辑 getAlbumsByArtist",
                () -> stepArtistAlbums(hander, artistId), null);

        // 步骤9：专辑搜索
        String albumIdFromSearch = runStep("专辑搜索 queryAlbumByName", () -> stepSearchAlbum(hander), null);

        String pickedAlbumId = StringUtils.isNotBlank(albumIdFromArtist) ? albumIdFromArtist : albumIdFromSearch;
        if (StringUtils.isBlank(pickedAlbumId) && music != null) {
            pickedAlbumId = music.getAlbumId();
            log.info("专辑链路兜底，使用歌曲详情里的专辑id = {}", pickedAlbumId);
        }
        final String albumId = pickedAlbumId;

        // 步骤10：专辑详情（含 tracks 翻页）
        runStep("专辑详情 queryAlbumById", () -> stepAlbumById(hander, albumId));

        // 步骤11：专辑曲目
        runStep("专辑曲目 getAlbumSongByAlbumsId", () -> stepAlbumSongs(hander, albumId));

        // 步骤12：专辑整轨转下载列表
        if (TEST_DOWNLOAD_ALBUM) {
            runStep("专辑下载列表 downloadAlbum", () -> stepDownloadAlbum(hander, albumId));
        }

        printSummary();
    }

    // ==================================================================== 各步骤

    /**
     * 搜索建议：接口要带 kinds=terms，返回的联想词在 results.suggestions[] 里
     */
    private static void stepSearchTip(AppleMusicHander hander) {
        List<String> tips = hander.searchTip(SEARCH_KEYWORD);
        log.info("搜索建议条数 = {}", tips == null ? "null" : tips.size());
        if (tips != null) {
            for (int i = 0; i < Math.min(5, tips.size()); i++) {
                log.info("  [{}] {}", i + 1, tips.get(i));
            }
        }
        check("搜索建议返回非空", tips != null && !tips.isEmpty());
    }

    /**
     * 关键字搜单曲，返回第一首的歌曲 id
     */
    private static String stepSearchSong(AppleMusicHander hander) {
        PlugSearchResult<PlugSearchMusicResult> result = hander.querySongByName(buildSearchKey(SEARCH_KEYWORD));
        if (result == null || result.getRecords() == null || result.getRecords().isEmpty()) {
            check("单曲搜索返回非空", false);
            return null;
        }
        List<PlugSearchMusicResult> records = result.getRecords();
        log.info("命中 {} 条，total = {}", records.size(), result.getSearchTotal());
        for (int i = 0; i < records.size(); i++) {
            PlugSearchMusicResult item = records.get(i);
            log.info("  [{}] id={} | {} | {} | {} | 歌手id={} | 档位={}", i + 1, item.getId(), item.getName(),
                    item.getArtistName(), item.getAlbumName(), item.getArtistids(), brTypesToString(item.getBrTypes()));
        }
        PlugSearchMusicResult first = records.get(0);
        check("单曲搜索结果字段完整", StringUtils.isNotBlank(first.getId())
                && StringUtils.isNotBlank(first.getName())
                && StringUtils.isNotBlank(first.getAlbumid())
                && first.getArtistName() != null && !first.getArtistName().isEmpty());
        return first.getId();
    }

    /**
     * 批量查详情（querySongByIds 是搜索/详情链路的底层方法，单独跑一次看列表长度）
     */
    private static void stepSongByIds(AppleMusicHander hander, String songId) {
        ArrayList<String> ids = new ArrayList<>();
        ids.add(songId);
        ArrayList<Music> musics = hander.querySongByIds(ids);
        log.info("查询 {} 个id，返回 {} 首", ids.size(), musics == null ? 0 : musics.size());
        printTracks(musics);
        check("批量详情返回非空", musics != null && !musics.isEmpty());
    }

    /**
     * 单曲详情，打印核心字段
     */
    private static Music stepSongById(AppleMusicHander hander, String songId) {
        Music music = hander.querySongById(songId);
        if (music == null) {
            check("单曲详情返回非空", false);
            return null;
        }
        log.info("歌曲id   = {}", music.getId());
        log.info("歌曲名称 = {}", music.getMusicName());
        log.info("歌手id   = {}，歌手名 = {}", music.getArtistsIds(), music.getMusicArtists());
        log.info("专辑     = {}（albumId={}）", music.getMusicAlbum(), music.getAlbumId());
        log.info("时长(ms) = {}", music.getMusicDuration());
        log.info("封面     = {}", shortUrl(music.getMusicImage()));
        log.info("标签     = {}", music.getTags());
        log.info("碟号/曲目号 = {} / {}", music.getCd(), music.getTrack());
        log.info("支持档位 = {}", brTypesToString(music.getBits()));
        check("单曲详情字段完整", StringUtils.isNotBlank(music.getMusicName())
                && StringUtils.isNotBlank(music.getAlbumId())
                && StringUtils.isNotBlank(music.getMusicImage())
                && music.getMusicDuration() != null
                && music.getBits() != null && !music.getBits().isEmpty());
        return music;
    }

    /**
     * 歌词：syllable-lyrics 要「开发者 token + media-user-token」，且必须走 amp-api 域名
     */
    private static void stepLyric(AppleMusicHander hander, String songId) {
        String lyric = hander.queryLyric(songId);
        int length = lyric == null ? 0 : lyric.length();
        log.info("歌词长度 = {}", length);
        if (StringUtils.isBlank(lyric)) {
            if (StringUtils.isBlank(MEDIA_USER_TOKEN)) {
                skip("歌词非空", "没有配置 media-user-token：歌词是受保护资源，只带 Authorization 时 Apple 固定 400 Insufficient Permissions，"
                        + "把网页版的 media-user-token 填到 MEDIA_USER_TOKEN 再跑");
            } else {
                //已经配了 token 还取不到就是真问题，不能再用「跳过」把它盖过去，具体错误码看上面的 apple 歌词告警
                log.info("  已配置 media-user-token 仍取不到歌词，错误码与排查方向见上面的 apple 歌词告警");
                check("歌词非空", false);
            }
            return;
        }
        String[] lines = lyric.split("\n");
        for (int i = 0; i < Math.min(5, lines.length); i++) {
            log.info("  {}", lines[i]);
        }
        check("歌词非空", true);
        //时间轴校验：Apple 的 TTML 超过 1 分钟后是「分:秒.毫秒」，按小时解析会把 01:0x 算成 61 分钟以上
        check("歌词时间轴正常", hasSaneTimestamp(lyric));
    }

    /**
     * 检查 LRC 时间戳是否合理：第一句不该晚于 2 分钟出现，且没有超过 60 分钟的离谱时间
     */
    private static boolean hasSaneTimestamp(String lyric) {
        boolean found = false;
        for (String line : lyric.split("\n")) {
            if (!line.startsWith("[")) {
                continue;
            }
            int close = line.indexOf(']');
            if (close < 0) {
                continue;
            }
            String time = line.substring(1, close);
            String[] parts = time.split(":");
            if (parts.length != 2) {
                continue;
            }
            try {
                int minutes = Integer.parseInt(parts[0]);
                if (minutes >= 60) {
                    log.info("  时间轴异常：{} -> {}", time, line);
                    return false;
                }
                if (!found) {
                    found = true;
                    if (minutes >= 2) {
                        log.info("  第一句歌词时间偏晚：{}", time);
                        return false;
                    }
                }
            } catch (NumberFormatException ignored) {
                // [ti:] [ar:] 这类非时间标签跳过
            }
        }
        return found;
    }

    /**
     * 歌手搜索，返回第一个歌手 id
     */
    private static String stepSearchArtist(AppleMusicHander hander) {
        PlugSearchResult<PlugSearchArtistResult> result = hander.queryArtistByName(buildSearchKey(SEARCH_KEYWORD));
        if (result == null || result.getRecords() == null || result.getRecords().isEmpty()) {
            check("歌手搜索返回非空", false);
            return null;
        }
        List<PlugSearchArtistResult> records = result.getRecords();
        log.info("命中 {} 条，total = {}", records.size(), result.getSearchTotal());
        PlugSearchArtistResult first = records.get(0);
        check("歌手搜索结果字段完整", StringUtils.isNotBlank(first.getArtistid()) && StringUtils.isNotBlank(first.getArtistName()));
        return first.getArtistid();
    }

    /**
     * 歌手详情
     */
    private static void stepArtistById(AppleMusicHander hander, String artistId) {
        Artists artists = hander.queryArtistById(artistId);
        if (artists == null) {
            check("歌手详情返回非空", false);
            return;
        }
        log.info("歌手名称 = {}（别名 {}）", artists.getMusicArtistsName(), artists.getMusicArtistsAlias());
        log.info("歌手简介 = {}", shortText(artists.getMusicArtistsDescribe()));
        log.info("歌手头像 = {}", shortUrl(artists.getMusicArtistsPhoto()));
        List<Album> albums = artists.getAlbums();
        log.info("专辑数   = {}（详情里带全部专辑）", albums == null ? 0 : albums.size());
        if (albums != null) {
            for (int i = 0; i < Math.min(5, albums.size()); i++) {
                Album album = albums.get(i);
                log.info("  id={} | {} | {} | {}", album.getAlbumId(), album.getAlbumName(),
                        album.getAlbumTime(), album.getAlbumArtist());
            }
        }
        check("歌手详情字段完整", StringUtils.isNotBlank(artists.getMusicArtistsName())
                && StringUtils.isNotBlank(artists.getMusicArtistsPhoto()));
        check("歌手详情带全部专辑", albums != null && !albums.isEmpty());
    }

    /**
     * 歌手名下的专辑列表，返回第一个专辑 id
     */
    private static String stepArtistAlbums(AppleMusicHander hander, String artistId) {
        if (StringUtils.isBlank(artistId)) {
            log.info("没有可用的歌手id，跳过");
            return null;
        }
        List<Album> albums = hander.getAlbumsByArtist(artistId);
        if (albums == null || albums.isEmpty()) {
            check("歌手专辑列表返回非空", false);
            return null;
        }
        log.info("专辑共 {} 张（含 next 翻页）", albums.size());
        for (int i = 0; i < Math.min(5, albums.size()); i++) {
            Album album = albums.get(i);
            log.info("  id={} | {} | {} | {}", album.getAlbumId(), album.getAlbumName(),
                    album.getAlbumTime(), album.getAlbumArtist());
        }
        Album first = albums.get(0);
        check("歌手专辑列表字段完整", StringUtils.isNotBlank(first.getAlbumId())
                && StringUtils.isNotBlank(first.getAlbumName())
                && StringUtils.isNotBlank(first.getAlbumImg()));
        return first.getAlbumId();
    }

    /**
     * 专辑搜索，返回第一个专辑 id
     */
    private static String stepSearchAlbum(AppleMusicHander hander) {
        PlugSearchResult<PlugSearchAlbumResult> result = hander.queryAlbumByName(buildSearchKey(SEARCH_KEYWORD));
        if (result == null || result.getRecords() == null || result.getRecords().isEmpty()) {
            check("专辑搜索返回非空", false);
            return null;
        }
        List<PlugSearchAlbumResult> records = result.getRecords();
        log.info("命中 {} 条，total = {}", records.size(), result.getSearchTotal());
        for (PlugSearchAlbumResult item : records) {
            log.info("  albumId={} | {} | 歌手={}（id={}）", item.getAlbumid(), item.getAlbumName(),
                    item.getArtistName(), item.getArtistid());
        }
        PlugSearchAlbumResult first = records.get(0);
        check("专辑搜索结果字段完整", StringUtils.isNotBlank(first.getAlbumid()) && StringUtils.isNotBlank(first.getAlbumName()));
        check("专辑搜索结果带歌手", StringUtils.isNotBlank(first.getArtistName())
                && StringUtils.isNotBlank(first.getArtistid()));
        return first.getAlbumid();
    }

    /**
     * 专辑详情，重点看 tracks 翻页是否把所有曲目抓全
     */
    private static void stepAlbumById(AppleMusicHander hander, String albumId) {
        if (StringUtils.isBlank(albumId)) {
            log.info("没有可用的专辑id，跳过");
            return;
        }
        Album album = hander.queryAlbumById(albumId);
        if (album == null) {
            check("专辑详情返回非空", false);
            return;
        }
        List<Music> musics = album.getMusics();
        log.info("专辑名称 = {}", album.getAlbumName());
        log.info("歌手     = {}（artistId={}）", album.getAlbumArtist(), album.getAlbumArtistId());
        log.info("发行日期 = {}", album.getAlbumTime());
        log.info("简介     = {}", shortText(album.getAlbumDescribe()));
        log.info("封面     = {}", shortUrl(album.getAlbumImg()));
        log.info("曲目数   = {}", musics == null ? 0 : musics.size());
        printTracks(musics);
        check("专辑详情字段完整", StringUtils.isNotBlank(album.getAlbumName())
                && StringUtils.isNotBlank(album.getAlbumImg())
                && musics != null && !musics.isEmpty());
    }

    /**
     * 专辑曲目列表
     */
    private static List<Music> stepAlbumSongs(AppleMusicHander hander, String albumId) {
        if (StringUtils.isBlank(albumId)) {
            log.info("没有可用的专辑id，跳过");
            return null;
        }
        List<Music> musics = hander.getAlbumSongByAlbumsId(albumId);
        log.info("曲目数 = {}", musics == null ? 0 : musics.size());
        printTracks(musics);
        check("专辑曲目返回非空", musics != null && !musics.isEmpty());
        return musics;
    }

    /**
     * 专辑整轨转下载列表（只验证条数和档位，不真正下载）
     */
    private static void stepDownloadAlbum(AppleMusicHander hander, String albumId) {
        if (StringUtils.isBlank(albumId)) {
            log.info("没有可用的专辑id，跳过");
            return;
        }
        ArrayList<DownloadInfo> downloadInfos =
                hander.downloadAlbum(albumId, PlugBrType.APPLE_ALAC_2000, null, false, null);
        log.info("下载条目 = {}", downloadInfos == null ? 0 : downloadInfos.size());
        if (downloadInfos != null) {
            for (int i = 0; i < Math.min(3, downloadInfos.size()); i++) {
                DownloadInfo info = downloadInfos.get(i);
                log.info("  id={} | {} | 插件={} | 档位={} | 支持码率={}", info.getDownloadMusicId(),
                        info.getDownloadMusicname(), info.getDownloadPlugName(), info.getDownloadBrType(),
                        info.getDownloadBits());
            }
        }
        check("专辑下载列表构造", downloadInfos != null && !downloadInfos.isEmpty());
    }

    // ==================================================================== 辅助

    /**
     * 写死配置缓存：storefront=cn、token=固定值，其余留默认（baseurl 走 api.music.apple.com，origin 走 music.apple.com）
     */
    private static void initConfig() {
        HashMap<String, SqConfig> map = new HashMap<>();
        map.put(SetConfigEnum.PLUG_APPLE_STOREFRONT.getKey(),
                buildConfig(SetConfigEnum.PLUG_APPLE_STOREFRONT, STOREFRONT));
        map.put(SetConfigEnum.PLUG_APPLE_TOKEN.getKey(),
                buildConfig(SetConfigEnum.PLUG_APPLE_TOKEN, TOKEN));
        if (StringUtils.isNotBlank(MEDIA_USER_TOKEN)) {
            map.put(SetConfigEnum.PLUG_APPLE_MEDIAUSERTOKEN.getKey(),
                    buildConfig(SetConfigEnum.PLUG_APPLE_MEDIAUSERTOKEN, MEDIA_USER_TOKEN));
        }
        SqConfigCache.setSqConfigMap(map);
        log.info("配置已写死：storefront={}，token={}...（长度 {}），media-user-token={}", STOREFRONT,
                TOKEN.substring(0, Math.min(20, TOKEN.length())), TOKEN.length(),
                StringUtils.isBlank(MEDIA_USER_TOKEN) ? "未配置（歌词会被 Apple 拒绝）" : "已配置");
    }

    private static SqConfig buildConfig(SetConfigEnum setConfigEnum, String value) {
        SqConfig sqConfig = new SqConfig();
        sqConfig.setConfigKey(setConfigEnum.getKey());
        sqConfig.setConfigName(setConfigEnum.getDescribe());
        sqConfig.setConfigValue(value);
        return sqConfig;
    }

    private static SearchKeyData buildSearchKey(String keyword) {
        SearchKeyData searchKeyData = new SearchKeyData();
        searchKeyData.setSearchkey(keyword)
                .setPlugName("apple")
                .setPageIndex(1)
                .setPageSize(PAGE_SIZE);
        return searchKeyData;
    }

    /**
     * 打印前几首曲目，方便核对碟号/曲目号/音质
     */
    private static void printTracks(List<Music> musics) {
        if (musics == null) {
            return;
        }
        for (int i = 0; i < Math.min(5, musics.size()); i++) {
            Music music = musics.get(i);
            log.info("  [{}] {} | {} | {} | cd={} track={} | 档位={}", i + 1, music.getId(), music.getMusicName(),
                    music.getMusicArtists(), music.getCd(), music.getTrack(), brTypesToString(music.getBits()));
        }
    }

    private static String brTypesToString(List<PlugBrType> brTypes) {
        if (brTypes == null || brTypes.isEmpty()) {
            return "无";
        }
        List<String> list = new ArrayList<>();
        for (PlugBrType brType : brTypes) {
            list.add(brType.getValue() + "(" + brType.getBit() + ")");
        }
        return String.join(",", list);
    }

    private static String shortText(String text) {
        if (StringUtils.isBlank(text)) {
            return "空";
        }
        return text.length() <= 60 ? text : text.substring(0, 60) + "...";
    }

    private static String shortUrl(String url) {
        if (StringUtils.isBlank(url)) {
            return "空";
        }
        int index = url.indexOf('?');
        String base = index > 0 ? url.substring(0, index) : url;
        return base.length() <= 110 ? base : base.substring(0, 110) + "...";
    }

    /**
     * 无返回值的步骤
     */
    private static void runStep(String name, RunnableStep step) {
        run(name, () -> {
            step.run();
            return null;
        });
    }

    /**
     * 有返回值的步骤，异常或返回空时用兜底值继续后面的链路
     */
    private static <T> T runStep(String name, SupplierStep<T> step, T fallback) {
        T value = run(name, step);
        if (value == null && fallback != null) {
            log.info("使用兜底值：{}", fallback);
            return fallback;
        }
        return value;
    }

    private static <T> T run(String name, SupplierStep<T> step) {
        log.info("\n########## {} ##########", name);
        try {
            return step.get();
        } catch (Exception e) {
            log.error("✗ {} 执行异常：{}", name, e.toString(), e);
            failCount++;
            return null;
        }
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passCount++;
            log.info("  ✅ {}", name);
        } else {
            failCount++;
            log.info("  ❌ {}", name);
        }
    }

    /**
     * 跳过（不计失败）：依赖权限/环境的检查
     */
    private static void skip(String name, String reason) {
        skipCount++;
        log.info("  ⏭️ {} 跳过：{}", name, reason);
    }

    private static void printBanner() {
        log.info("======================================================");
        log.info("  Apple Music · AppleMusicHander 对外接口联调测试");
        log.info("  storefront={}，关键字={}", STOREFRONT, SEARCH_KEYWORD);
        log.info("======================================================");
    }

    private static void printSummary() {
        log.info("\n======================================================");
        log.info("  测试结束：通过 {} 项，失败 {} 项，跳过 {} 项", passCount, failCount, skipCount);
        log.info("  每个请求的 httpCode 都在上面日志里，正常应全部为 200");
        log.info("  歌词走 amp-api.music.apple.com，且需要订阅账号的 media-user-token");
        log.info("======================================================");
    }

    @FunctionalInterface
    private interface RunnableStep {
        void run() throws Exception;
    }

    @FunctionalInterface
    private interface SupplierStep<T> {
        T get() throws Exception;
    }
}
