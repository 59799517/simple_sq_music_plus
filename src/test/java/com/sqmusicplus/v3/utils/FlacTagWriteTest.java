package com.sqmusicplus.v3.utils;

import lombok.extern.slf4j.Slf4j;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FLAC 写标签回归：jaudiotagger 2.0.3 用 {@code RandomAccessFile("rws")} 整份复制音频数据，
 * HDD 上会掉到 1MB/s、同目录留下缓慢增长的 .tmp；3.0.1 改成 "rw"，且本项目关掉了
 * {@code preserveFileIdentity}（走 tmp → rename 而不是再拷回原文件）。
 * <p>这个用例守两件事：<b>耗时不再退化</b>、<b>写完不留 .tmp</b>，标签和封面确实能读回来。</p>
 * <p>样本用 ffmpeg 现场合成（约 18MB、3 分钟粉噪 FLAC + 500x500 封面）；没有 ffmpeg 时跳过，
 * 不阻塞无 ffmpeg 的环境跑测试。</p>
 */
@Slf4j
class FlacTagWriteTest {

    private static final long SLOW_THRESHOLD_MS = 20_000;

    @Test
    void flacTagWrite_shouldBeFastAndCleanTemp() throws Exception {
        File dir = new File("target/flac-tag-verify").getAbsoluteFile();
        File sample = new File(dir, "sample.flac");
        File cover = new File(dir, "cover.jpg");
        if (!sample.exists() || !cover.exists()) {
            if (!prepareSamples(dir, sample, cover)) {
                log.warn("没有可用的 ffmpeg，跳过 FLAC 写标签用例");
                return;
            }
        }

        File target = new File(dir, "tagged.flac");
        Files.copy(sample.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);

        long start = System.nanoTime();
        MusicUtils.setMediaFileInfo(target, "测试标题", "测试专辑", "歌手A;歌手B", "备注",
                "[00:01.00]测试歌词", cover, "歌手A", "2024", 1, 2, "流行");
        long cost = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        log.info("FLAC 写标签耗时 {}ms（{}MB，{}）", cost,
                String.format("%.1f", target.length() / 1024.0 / 1024.0), target.getName());
        assertTrue(cost < SLOW_THRESHOLD_MS,
                "写标签耗时 " + cost + "ms 超过阈值 " + SLOW_THRESHOLD_MS + "ms，标签库写盘模式可能又退化成同步写");

        // 标签与封面都要能读回来
        AudioFile af = AudioFileIO.read(target);
        assertNotNull(af.getTag(), "写完标签后读不到 tag");
        assertEquals("测试标题", af.getTag().getFirst(FieldKey.TITLE));
        assertEquals("测试专辑", af.getTag().getFirst(FieldKey.ALBUM));
        assertEquals("歌手A", af.getTag().getFirst(FieldKey.ALBUM_ARTIST));
        assertNotNull(af.getTag().getFirstArtwork(), "封面没写进去");

        // 同目录不允许残留 .tmp
        String[] leftovers = dir.list((d, name) -> name.endsWith(".tmp"));
        assertTrue(leftovers == null || leftovers.length == 0,
                "写完标签残留临时文件：" + Arrays.toString(leftovers));
    }

    /**
     * 合成样本：3 分钟粉噪 FLAC（压缩率低，体积够大）+ 500x500 封面
     */
    private static boolean prepareSamples(File dir, File sample, File cover) {
        if (!dir.exists() && !dir.mkdirs()) {
            log.warn("样本目录创建失败：{}", dir);
            return false;
        }
        boolean flac = run("ffmpeg", "-y", "-f", "lavfi", "-i",
                "anoisesrc=d=180:c=pink:r=44100:a=0.6", "-ac", "2", "-c:a", "flac",
                "-compression_level", "5", sample.getAbsolutePath());
        boolean jpg = run("ffmpeg", "-y", "-f", "lavfi", "-i",
                "color=c=steelblue:s=500x500", "-frames:v", "1", cover.getAbsolutePath());
        return flac && jpg && sample.exists() && cover.exists();
    }

    private static boolean run(String... cmd) {
        try {
            Process process = new ProcessBuilder(cmd).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return process.waitFor(120, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (Exception e) {
            log.warn("执行 {} 失败：{}", cmd[0], e.getMessage());
            return false;
        }
    }
}
