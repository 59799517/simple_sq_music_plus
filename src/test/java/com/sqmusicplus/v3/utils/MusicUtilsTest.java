package com.sqmusicplus.v3.utils;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 标签写入回归测试
 * <p>重点是 m4a：以前 MusicUtils 按文件头判类型、非 flac/ogg 一律走 MP3FileReader，
 * 于是 .m4a 被当成 mp3 解析并抛 {@code No audio header found within xxx.m4a}，整首下载被判失败。</p>
 *
 * @author shang
 */
class MusicUtilsTest {

    /**
     * 本机样本，找不到就跳过（不硬依赖某台机器的音乐目录）
     */
    private static final File M4A_SAMPLE = new File(
            "D:/music/工体东路没有人/A Southern City In A Late Spring Day (春末的南方城市) [Live].m4a");

    @Test
    @DisplayName("m4a 能正常写入标题/专辑/歌手等标签")
    void writesTagsIntoM4a() throws Exception {
        Assumptions.assumeTrue(M4A_SAMPLE.exists(), "缺少 m4a 样本：" + M4A_SAMPLE.getAbsolutePath());

        File copy = File.createTempFile("musicutils_m4a_", ".m4a");
        copy.deleteOnExit();
        Files.copy(M4A_SAMPLE.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
        long sizeBefore = copy.length();

        MusicUtils.setMediaFileInfo(copy, "测试标题", "测试专辑", "测试歌手", "测试备注",
                "[00:00.00]测试歌词", null, "测试歌手", "2021", 1, 3, "Pop");

        AudioFile af = AudioFileIO.read(copy);
        assertEquals("测试标题", af.getTag().getFirst(FieldKey.TITLE));
        assertEquals("测试专辑", af.getTag().getFirst(FieldKey.ALBUM));
        assertEquals("测试歌手", af.getTag().getFirst(FieldKey.ARTIST));
        assertEquals("2021", af.getTag().getFirst(FieldKey.YEAR));
        assertEquals("Pop", af.getTag().getFirst(FieldKey.GENRE));
        assertEquals("3", af.getTag().getFirst(FieldKey.TRACK));
        assertEquals("1", af.getTag().getFirst(FieldKey.DISC_NO));
        assertTrue(copy.length() > 0, "写标签后文件不应为空");
        assertTrue(copy.length() >= sizeBefore / 2, "写标签不应把音频裁掉");
    }
}
