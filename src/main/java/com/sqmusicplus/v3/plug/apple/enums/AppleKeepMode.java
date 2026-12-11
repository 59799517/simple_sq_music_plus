package com.sqmusicplus.v3.plug.apple.enums;

import com.sqmusicplus.v3.utils.StringUtils;

/**
 * apple 下载文件保留方式
 * <p>对应配置项 {@code plug.apple.download.keepmode}，决定「转不转、转完留不留原始文件」：</p>
 * <ul>
 *     <li>{@link #BOTH}：原始 m4a 与转码后的 flac/mp3 都留</li>
 *     <li>{@link #ORIGINAL}：不转码，只留 apple 原生的 m4a</li>
 *     <li>{@link #TRANSCODED}：只留转码后的 flac/mp3（默认）</li>
 * </ul>
 * <p>默认值从 v3 起是 {@link #TRANSCODED}：用户要的是 flac/mp3，而 m4a 只有苹果生态好用。
 * 历史库里写死的 {@code original} 会在启动时一次性迁到 {@code transcoded}
 * （见 {@code AppleWrapperApiUtils#migrateLegacyKeepMode}）。</p>
 *
 * @author shang
 */
public enum AppleKeepMode {

    /**
     * 保留原始文件与转码文件
     */
    BOTH("both", "保留原始文件+转码文件"),

    /**
     * 只保留原始文件，不做转码
     */
    ORIGINAL("original", "仅原始文件（不转码）"),

    /**
     * 只保留转码文件
     */
    TRANSCODED("transcoded", "仅转码文件（flac/mp3）");

    private final String value;

    private final String describe;

    AppleKeepMode(String value, String describe) {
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
     * 按配置值取枚举，空值/未知值回落 {@link #TRANSCODED}（默认产出 flac/mp3）
     *
     * @param value 配置值，如 both / original / transcoded
     * @return 对应的枚举，不会返回 null
     */
    public static AppleKeepMode from(String value) {
        if (StringUtils.isBlank(value)) {
            return TRANSCODED;
        }
        String trimmed = value.trim();
        for (AppleKeepMode mode : values()) {
            if (mode.value.equalsIgnoreCase(trimmed)) {
                return mode;
            }
        }
        return TRANSCODED;
    }

    /**
     * 设置页下拉选项（写进 sq_config.config_options）
     *
     * @return JSON 数组文本
     */
    public static String optionsJson() {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < values().length; i++) {
            AppleKeepMode mode = values()[i];
            if (i > 0) {
                builder.append(',');
            }
            builder.append("{\"label\":\"").append(mode.describe)
                    .append("\",\"value\":\"").append(mode.value).append("\"}");
        }
        return builder.append(']').toString();
    }
}
