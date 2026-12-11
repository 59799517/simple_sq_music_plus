package com.sqmusicplus.v3.utils;

import lombok.extern.slf4j.Slf4j;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * m4a 标签写入自测：用 200MB 的 faststart m4a 验证 ffmpeg 路径
 * <p>不联网，样本来自本机音乐库（D:/tmp-mp4test），跑完清掉临时目录。</p>
 *
 * @author shang
 */
@Slf4j
public class Mp4TagFallbackTest {

    private static final File DIR = new File("D:/tmp-mp4test");

    private static int pass = 0;

    private static int fail = 0;

    public static void main(String[] args) throws Exception {
        File src = new File(DIR, "big.m4a");
        File cover = new File(DIR, "cover.jpg");
        if (!src.isFile()) {
            log.error("样本不存在：{}", src.getAbsolutePath());
            return;
        }
        log.info("样本：{}（{}MB）", src.getName(), src.length() / 1024 / 1024);

        String ffmpeg = Mp4TagFallback.ffmpegPath();
        log.info("解析到的 ffmpeg：{}", ffmpeg);
        check("能解析到 ffmpeg", ffmpeg != null);
        if (ffmpeg == null) {
            return;
        }

        // 1. 带封面的常规写标签
        File withCover = copy(src, "with-cover.m4a");
        Mp4TagFallback.Mp4Meta meta = new Mp4TagFallback.Mp4Meta(
                "Beat It", "Thriller", "Michael Jackson", "Michael Jackson",
                "1982", "Pop", "4", "1", "test comment", "test lyric");
        long start = System.nanoTime();
        boolean ok = Mp4TagFallback.rewrite(withCover, meta, cover, ffmpeg);
        long ms = (System.nanoTime() - start) / 1_000_000L;
        log.info("带封面重写：ok={}，{}MB，耗时 {}ms", ok, withCover.length() / 1024 / 1024, ms);
        check("200MB 带封面重写成功", ok);
        check("重写后体积没有明显缩水", withCover.length() > src.length() * 9 / 10);
        check("重写后仍能定位 mdat", Mp4TagFallback.hasLocatableMdat(withCover));
        checkTags(withCover, true);

        // 2. 不给新封面，原封面必须保留
        File keepCover = copy(withCover, "keep-cover.m4a");
        boolean ok2 = Mp4TagFallback.rewrite(keepCover, meta, null, ffmpeg);
        check("无新封面重写成功", ok2);
        checkTags(keepCover, true);

        // 3. 源文件自带封面、这次没给新封面：旧封面必须保留（不能因为 -map 不带 v 就丢了）
        File noCover = copy(src, "no-cover.m4a");
        boolean ok3 = Mp4TagFallback.rewrite(noCover, meta, null, ffmpeg);
        check("不传封面也能写成功", ok3);
        checkTags(noCover, true);

        // 4. MusicUtils 端到端：真实下载链路就是调这个方法
        File viaUtils = copy(src, "via-utils.m4a");
        try {
            MusicUtils.setMediaFileInfo(viaUtils, "Beat It", "Thriller", "Michael Jackson",
                    "test comment", "test lyric", cover, "Michael Jackson", "1982", 1, 4, "Pop");
            check("MusicUtils 端到端不抛异常", true);
        } catch (Exception e) {
            log.error("MusicUtils 端到端失败", e);
            check("MusicUtils 端到端不抛异常", false);
        }
        checkTags(viaUtils, true);

        // 5. 标签库残留 .tmp 的清理
        File stale = new File(DIR, "no-cover_m4a1234567.tmp");
        Files.write(stale.toPath(), new byte[]{1, 2, 3});
        stale.setLastModified(System.currentTimeMillis() - 3600_000L);
        Mp4TagFallback.deleteStaleTagTemp(noCover);
        check("残留 .tmp 被清理", !stale.exists());

        log.info("\n======================================================");
        log.info("  Mp4TagFallbackTest 结束：通过 {} 项，失败 {} 项", pass, fail);
        log.info("======================================================");
        if (fail == 0) {
            deleteAll();
        }
    }

    private static void checkTags(File file, boolean expectCover) {
        try {
            AudioFile af = AudioFileIO.read(file);
            Tag tag = af.getTag();
            log.info("  读回：TITLE={}，ALBUM={}，ARTIST={}，TRACK={}，artwork={}",
                    tag.getFirst(FieldKey.TITLE), tag.getFirst(FieldKey.ALBUM),
                    tag.getFirst(FieldKey.ARTIST), tag.getFirst(FieldKey.TRACK),
                    tag.getArtworkList() == null ? 0 : tag.getArtworkList().size());
            check("TITLE 写对", "Beat It".equals(tag.getFirst(FieldKey.TITLE)));
            check("ALBUM 写对", "Thriller".equals(tag.getFirst(FieldKey.ALBUM)));
            check("ARTIST 写对", "Michael Jackson".equals(tag.getFirst(FieldKey.ARTIST)));
            check("TRACK 写对", "4".equals(tag.getFirst(FieldKey.TRACK)));
            int artworks = tag.getArtworkList() == null ? 0 : tag.getArtworkList().size();
            check(expectCover ? "封面存在" : "无封面时不凭空造封面", expectCover ? artworks > 0 : artworks == 0);
        } catch (Exception e) {
            log.error("读回标签失败：{}", file.getName(), e);
            check("标签读回", false);
        }
    }

    private static File copy(File src, String name) throws Exception {
        File target = new File(DIR, name);
        Files.copy(src.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    private static void check(String what, boolean ok) {
        if (ok) {
            pass++;
            log.info("  ✅ {}", what);
        } else {
            fail++;
            log.error("  ❌ {}", what);
        }
    }

    private static void deleteAll() {
        File[] files = DIR.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            //样本留着，方便反复跑
            if (file.getName().startsWith("src") || file.getName().startsWith("big")
                    || file.getName().startsWith("cover")) {
                continue;
            }
            if (!file.delete()) {
                log.warn("删不掉：{}", file.getName());
            }
        }
    }
}
