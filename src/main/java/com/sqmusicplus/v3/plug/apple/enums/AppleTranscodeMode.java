package com.sqmusicplus.v3.plug.apple.enums;

import com.sqmusicplus.v3.utils.StringUtils;

/**
 * apple 下载后的转码目标格式
 * <p>对应配置项 {@code plug.apple.download.transcode}。是否真的转码由
 * {@link AppleKeepMode} 决定（{@code ORIGINAL} 不转，{@code BOTH}/{@code TRANSCODED} 才转），
 * 这里只决定「转成什么」：</p>
 * <ul>
 *     <li>{@link #AUTO}：按源码率自动选——无损（alac）转 flac，有损（aac 系）转 mp3，
 *         多声道（ac3/atmos）也转 flac（flac 支持 5.1/7.1，但 Atmos 对象层会丢，只剩 5.1 核心）</li>
 *     <li>{@link #NONE}：不转码，一律保留 m4a</li>
 *     <li>{@link #FLAC}：强制转 flac（有损源转出来是"假无损"，只换来兼容性）</li>
 *     <li>{@link #MP3}：强制转 mp3（多声道源会降到 2 声道，有损源是二次编码）</li>
 * </ul>
 *
 * @author shang
 */
public enum AppleTranscodeMode {

    /**
     * 按源码率自动选择目标格式
     */
    AUTO("auto", "自动（无损/多声道转 flac、有损转 mp3）"),

    /**
     * 不转码
     */
    NONE("none", "不转码（保留 m4a）"),

    /**
     * 强制转 flac
     */
    FLAC("flac", "转 flac"),

    /**
     * 强制转 mp3
     */
    MP3("mp3", "转 mp3");

    private final String value;

    private final String describe;

    AppleTranscodeMode(String value, String describe) {
        this.value = value;
        this.describe = describe;
    }

    public String getValue() {
        return value;
    }

    public String getDescribe() {
        return describe;
    }

    /**
     * 按配置值取枚举，空值/未知值一律回落 {@link #AUTO}
     *
     * @param value 配置值，如 auto / none / flac / mp3
     * @return 对应的枚举，不会返回 null
     */
    public static AppleTranscodeMode from(String value) {
        if (StringUtils.isBlank(value)) {
            return AUTO;
        }
        String trimmed = value.trim();
        for (AppleTranscodeMode mode : values()) {
            if (mode.value.equalsIgnoreCase(trimmed)) {
                return mode;
            }
        }
        return AUTO;
    }

    /**
     * 设置页下拉选项（写进 sq_config.config_options）
     *
     * @return JSON 数组文本
     */
    public static String optionsJson() {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < values().length; i++) {
            AppleTranscodeMode mode = values()[i];
            if (i > 0) {
                builder.append(',');
            }
            builder.append("{\"label\":\"").append(mode.describe)
                    .append("\",\"value\":\"").append(mode.value).append("\"}");
        }
        return builder.append(']').toString();
    }
}
