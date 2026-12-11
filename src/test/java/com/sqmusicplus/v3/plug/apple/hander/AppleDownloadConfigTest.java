package com.sqmusicplus.v3.plug.apple.hander;

import com.sqmusicplus.v3.base.entity.SqConfig;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.plug.apple.enums.AppleKeepMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * apple 下载保留方式配置的解析测试
 * <p>只验证配置读取与回落规则，不触发任何网络请求。</p>
 */
@DisplayName("apple 下载保留方式")
class AppleDownloadConfigTest {

    /**
     * 当前用例的配置快照，每个用例前重置
     */
    private static final HashMap<String, SqConfig> CONFIGS = new HashMap<>();

    @BeforeEach
    void resetConfigs() {
        CONFIGS.clear();
        SqConfigCache.setSqConfigMap(CONFIGS);
    }



    @Test
    @DisplayName("保留方式默认为仅转码（flac/mp3），配置值大小写不敏感，非法值回落默认")
    void keepModeResolve() {
        AppleMusicHander hander = new AppleMusicHander();

        put(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE, "");
        assertEquals(AppleKeepMode.TRANSCODED, hander.getDownloadKeepMode());

        put(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE, "BOTH");
        assertEquals(AppleKeepMode.BOTH, hander.getDownloadKeepMode());

        put(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE, "original");
        assertEquals(AppleKeepMode.ORIGINAL, hander.getDownloadKeepMode());

        put(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE, "whatever");
        assertEquals(AppleKeepMode.TRANSCODED, hander.getDownloadKeepMode());
    }

    @Test
    @DisplayName("设置页下拉选项包含三种保留方式")
    void keepModeOptions() {
        String options = AppleKeepMode.optionsJson();
        assertTrue(options.contains("\"value\":\"both\""), options);
        assertTrue(options.contains("\"value\":\"original\""), options);
        assertTrue(options.contains("\"value\":\"transcoded\""), options);
    }

    private static void put(SetConfigEnum configEnum, String value) {
        SqConfig config = new SqConfig();
        config.setConfigKey(configEnum.getKey());
        config.setConfigName(configEnum.getDescribe());
        config.setConfigValue(value);
        CONFIGS.put(configEnum.getKey(), config);
        SqConfigCache.setSqConfigMap(CONFIGS);
    }
}
