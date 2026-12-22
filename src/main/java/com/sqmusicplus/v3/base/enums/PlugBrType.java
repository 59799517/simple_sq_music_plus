package com.sqmusicplus.v3.base.enums;


import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;

@Slf4j
public enum PlugBrType {

    KW_MP3_128( "128kmp3", "mp3", 128,"kw","nKwSearchHander","kw_mp3_128"),
    KW_MP3_192( "192kmp3", "mp3", 192,"kw","nKwSearchHander","kw_mp3_192"),
    KW_MP3_320( "320kmp3", "mp3", 320,"kw","nKwSearchHander","kw_mp3_320"),
    KW_APE_1000( "1000kape", "ape", 1000,"kw","nKwSearchHander","kw_ape_1000"),
    KW_FLAC_2000( "2000kflac", "flac", 2000,"kw","nKwSearchHander","kw_flac_2000"),
//    MG_FLAC_2000("ZQ","flac",2000,"mg","mgHander","mg_flac_2000"),
//    MG_FLAC_1000("SQ","flac",1000,"mg","mgHander","mg_flac_1000"),
    MG_MP3_320("HQ","mp3",320,"mg","mgHander","mg_mp3_320"),
    MG_MP3_128("PQ","mp3",128,"mg","mgHander","mg_mp3_128"),
    MG_MP3_64("LQ","mp3",64,"mg","mgHander","mg_mp3_64"),
//
//    QQ_MP3_128("HQ_M500","mp3",128,"qq","qqHander","qq_mp3_128"),
//    QQ_MP3_320("HQ_M800","mp3",320,"qq","qqHander","qq_mp3_320"),
//    QQ_Flac_2000("SQ_F000","flac",2000,"qq","qqHander","qq_flac_2000"),
//    QQ_Flac_3000("HR_RS01","flac",3000,"qq","qqHander","qq_flac_3000"),
//    QQ_Flac_4000("HR_Q000","flac",3000,"qq","qqHander","qq_flac_4000"),
//    QQ_Flac_5000("HR_AI00","flac",3000,"qq","qqHander","qq_flac_5000"),

    NETEASE_MP3_128("standard", "mp3", 128,"netease","neteaseHander","netease_mp3_128"),
    NETEASE_MP3_192("higher", "mp3", 192,"netease","neteaseHander","netease_mp3_192"),
    NETEASE_MP3_320("exhigh", "mp3", 320,"netease","neteaseHander","netease_mp3_320"),
    NETEASE_FLAC_2000("lossless", "flac", 2000,"netease","neteaseHander","netease_flac_2000"),
    NETEASE_FLAC_3000("hires", "flac", 3000,"netease","neteaseHander","netease_flac_3000"),



    QQVIP_MP3_128("128","mp3",128,"qqvip","qqvipHander","qqvip_mp3_128"),
    QQVIP_MP3_320("320","mp3",320,"qqvip","qqvipHander","qqvip_mp3_320"),
    QQVIP_Flac_2000("flac","flac",2000,"qqvip","qqvipHander","qqvip_flac_2000"),
    QQVIP_Flac_3000("flac","flac",3000,"qqvip","qqvipHander","qqvip_flac_3000"),
    QQVIP_Flac_4000("flac","flac",4000,"qqvip","qqvipHander","qqvip_flac_4000"),
    QQVIP_Flac_5000("flac","flac",5000,"qqvip","qqvipHander","qqvip_flac_5000"),
    QQVIP_Ape_2000("ape","ape",2000,"qqvip","qqvipHander","qqvip_ape_2000"),
    QQVIP_M4A_2000("m4a","m4a",3000,"qqvip","qqvipHander","qqvip_m4a_2000"),


    Free_Download_2000("flac","flac",2000,"free","freeMp3Hander","free_flac_2000"),

    KG_MP3_128("128", "mp3", 128,"kg","kgHander","kg_mp3_128"),
//    KG_MP3_320("320", "mp3", 320,"kg","kgHander","kg_mp3_320"),
//    KG_Flac_890("flac", "flac", 890,"kg","kgHander","kg_flac_890"),
//    KG_Flac_2000("flac", "flac", 2000,"kg","kgHander","kg_flac_2000"),
//    KG_Flac_3000("high", "flac", 3000,"kg","kgHander","kg_flac_3000"),
//    KG_Flac_4000("viper_atmos", "flac", 4000,"kg","kgHander","kg_flac_4000"),
//    KG_Flac_5000("viper_tape", "flac", 5000,"kg","kgHander","kg_flac_5000"),


    //apple：一个档位一个类型，和 Apple 官方音质档位一一对应
    //（value = wrapper/amdl m3u8 里的音频编码器名，m3u8 里 alac 两档同名，靠 init 的 alac 参数区分）
    //  高效率      HE-AAC ≈64kbps                    -> APPLE_AAC_HE_64
    //  中档        AAC 128kbps                       -> APPLE_AAC_128
    //  高品质      AAC 256kbps                       -> APPLE_AAC_256
    //  Dolby Audio 5.1/7.1 AC-3 640kbps              -> APPLE_AC3_640
    //  无损        ALAC ≤24bit/48kHz                 -> APPLE_ALAC_2000
    //  高解析无损  ALAC ≤24bit/192kHz                -> APPLE_ALAC_HIRES_6000
    //  杜比全景声  E-AC-3 JOC ≈768kbps               -> APPLE_ATMOS_768
    //  空间音频下混（Atmos 的派生物，普通设备可播）   -> APPLE_AAC_BINAURAL_256 / APPLE_AAC_DOWNMIX_256
    //ALAC 的 bit 只是档位排序用的名义码率（无损码率随内容浮动，实测 16/44.1 约 975kbps）
    APPLE_AAC_HE_64("aac-he", "m4a", 64, "apple", "appleMusicHander", "apple_aac_he_64"),
    APPLE_AAC_128("aac-legacy", "m4a", 128, "apple", "appleMusicHander", "apple_aac_128"),
    APPLE_AAC_256("aac", "m4a", 256, "apple", "appleMusicHander", "apple_aac_256"),
    APPLE_AAC_BINAURAL_256("aac-binaural", "m4a", 256, "apple", "appleMusicHander", "apple_aac_binaural_256"),
    APPLE_AAC_DOWNMIX_256("aac-downmix", "m4a", 256, "apple", "appleMusicHander", "apple_aac_downmix_256"),
    APPLE_AC3_640("ac3", "m4a", 640, "apple", "appleMusicHander", "apple_ac3_640"),
    APPLE_ALAC_2000("alac", "m4a", 2000, "apple", "appleMusicHander", "apple_alac_2000"),
    APPLE_ALAC_HIRES_6000("alac-hires", "m4a", 6000, "apple", "appleMusicHander", "apple_alac_hires_6000"),
    APPLE_ATMOS_768("atmos", "m4a", 768, "apple", "appleMusicHander", "apple_atmos_768"),

    TIDAL_M4A_320("HIGH","mp3",320,"tidal","tidalSearchHander","tidal_m4a_320"),
    TIDAL_FLAC_LOSSLESS("LOSSLESS","flac",1411,"tidal","tidalSearchHander","tidal_flac_lossless"),
    TIDAL_HI_FLAC_RES_LOSSLESS("HI_RES_LOSSLESS","flac",2800,"tidal","tidalSearchHander","tidal_flac_res_lossless"),

    QOBUZ_MP3_320("320","mp3",320,"qobuz","qobuzSearchHander","qobuz_mp3_320"),
    QOBUZ_FLAC_LOSSLESS("lossless","flac",1411,"qobuz","qobuzSearchHander","qobuz_flac_lossless"),
    QOBUZ_FLAC_HIRES("hires","flac",2800,"qobuz","qobuzSearchHander","qobuz_flac_hires"),

    ; // 汽水音乐暂时屏蔽，原 QISHUI_* 档位已注释
    //汽水音乐（Qishui / 抖音音乐 LunaPC）——暂时屏蔽
    //档位对齐汽水 track.bit_rates[].quality 实际返回的音质：
    //  medium(标准 约66kbps) / higher(较高 约132kbps) / highest(极高 约260kbps)
    //  lossless(无损 约806kbps) / spatial(空间音频，暂不单独暴露)
    //标准 medium
    // QISHUI_M4A_128("medium","m4a",128,"qishui","qishuiHander","qishui_m4a_128"),
    //较高 higher
    // QISHUI_M4A_192("higher","m4a",192,"qishui","qishuiHander","qishui_m4a_192"),
    //极高 highest
    // QISHUI_M4A_320("highest","m4a",320,"qishui","qishuiHander","qishui_m4a_320"),
    //无损 lossless（需登录VIP；免费曲若上游提供 lossless 也可经 media_v2 拿到）
    // QISHUI_FLAC_2000("lossless","flac",2000,"qishui","qishuiHander","qishui_flac_2000"),
    //320kbps MP3（官方不下发 mp3 码流：取无损 FLAC 优先，其次最高档 AAC，本地 ffmpeg 转码 320k）
    // QISHUI_MP3_320("mp3_320","mp3",320,"qishui","qishuiHander","qishui_mp3_320");






    /**
     * 改造前的老 id → 新档位
     * <p>前端缓存、历史配置里可能还留着改造前的 id，找不到就会解析成 null（下载直接失败），
     * 这里做一次映射兜底。</p>
     * <p><b>注意：</b>{@code apple_aac_320} / {@code apple_aac_binaural_320} 这类旧名是按
     * 「听感等效 MP3 320kbps」起的展示名，<b>不是码率</b>。Apple Music 从不提供 320kbps 流，
     * 最高有损档是 AAC-LC 256kbps（清单里 {@code BANDWIDTH=256000}），可下载档位只有
     * HE-AAC 64 / AAC 128 / AAC 256 三档，再往上就是 ALAC 无损和高解析无损。
     * 要真 320 只能从 ALAC 无损本地转码出 mp3/aac，不是 Apple 的下发档位。</p>
     */
    private static final Map<String, PlugBrType> LEGACY_ID = Map.of(
            "apple_aac_he_128", APPLE_AAC_HE_64,
            "apple_aac_legacy_192", APPLE_AAC_128,
            "apple_aac_320", APPLE_AAC_256,
            "apple_aac_binaural_320", APPLE_AAC_BINAURAL_256,
            "apple_aac_downmix_320", APPLE_AAC_DOWNMIX_256,
            "apple_atmos_4000", APPLE_ATMOS_768);

    String value;
    String type;
    Integer bit;

    String plugName;

    String springName;
    String id;


    PlugBrType(String value, String type, Integer bit, String plugName, String springName, String id) {
        this.value = value;
        this.type = type;
        this.bit = bit;
        this.plugName = plugName;
        this.springName = springName;
        this.id = id;
    }

    public String getValue() {
        return value;
    }

    public String getType() {
        return type;
    }

    public Integer getBit() {
        return bit;
    }

    public String getPlugName() {
        return plugName;
    }

    public String getSpringName() {
        return springName;
    }

    public String getId() {
        return id;
    }
    //根据id找出枚举
    public static PlugBrType findById(String id) {
        if (id == null) {
            return null;
        }
        for (PlugBrType value : PlugBrType.values()) {
            if (value.getId().equals(id)) {
                return value;
            }
        }
        //老 id 兼容：前端缓存、历史配置里可能还是改造前的档位名
        return LEGACY_ID.get(id);
    }
    //根据plugName和bit找出枚举
    public static PlugBrType findByPlugNameAndBit(String plugName, Integer bit) {
        for (PlugBrType value : PlugBrType.values()) {
            if (value.getPlugName().equals(plugName) && value.getBit().equals(bit)) {
                return value;
            }
        }
        return null;
    }


    /**
     * apple 解析不出音质时的兜底档位
     * <p>以前返回「全部档位」，结果是 wrapper 一挂、UI 就把 alac/atmos 全部勾上，
     * 用户以为能下无损，实际下载时降级。这里只给最保守的一档。</p>
     */
    public static List<PlugBrType> getAppleFallbackTypes() {
        return List.of(APPLE_AAC_256);
    }

    /**
     * 根据 type（文件格式如 flac/mp3）和 plugName 找出该类型中 bit 最大的枚举
     * 当 type 为 "auto" 时，不区分格式，取该 plugName 下所有类型中 bit 最大的枚举
     * @param type 文件格式，例如 "flac"、"mp3"、"ape"、"m4a"、"wav"，或 "auto" 表示不区分类型
     * @param plugName 插件名称，例如 "kw"、"qq"、"netease"
     * @return bit 最大的 PlugBrType，如果没有匹配的则返回 null
     */
    public static PlugBrType findMaxByTypeAndPlugName(String type, String plugName) {
        PlugBrType result = null;
        boolean isAuto = "auto".equals(type);
        for (PlugBrType value : PlugBrType.values()) {
            if (value.getPlugName().equals(plugName) && (isAuto || value.getType().equals(type))) {
                if (result == null || value.getBit() > result.getBit()) {
                    result = value;
                }
            }
        }
        return result;
    }


    /**
     * 根据 type（文件格式如 flac/mp3）和 plugName 找出该类型中 bit 最大的枚举
     * @param type
     * @param plugName
     * @param bits
     * @return
     */
    public static PlugBrType findMaxByTypeAndPlugNameAndBits(String type, String plugName, List<PlugBrType> bits) {
        PlugBrType result = null;
        boolean isAuto = "auto".equals(type);
        if (isAuto){
            //如果是自动则获取所有类型中 bits 方法中的所有枚举 最大的枚举
            for (PlugBrType bit : bits) {
                if (bit.getPlugName().equals(plugName)) {
                    if (result == null || bit.getBit() > result.getBit()) {
                        result = bit;
                    }
                }
            }
        }

        else{
            //否则获取 type 类型中 bits 方法中的所有枚举 最大的枚举
            for (PlugBrType bit : bits) {
                if (bit.getPlugName().equals(plugName) && bit.getType().equals(type)) {
                    if (result == null || bit.getBit() > result.getBit()) {
                        result = bit;
                    }
                }
            }
        }
        return result;
    }

}
