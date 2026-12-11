package com.sqmusicplus.v3.plug.apple.enums;

/**
 * @Classname AppleTokenType
 * @Description Apple 登录 token 类型
 * <p>
 * 本服务从 wrapper 数据卷里的 kvs.sqlitedb 解析出两类 token：
 * <ul>
 *     <li>dev：开发者 token（JWT），对应请求头 `Authorization: Bearer`，wrapper 会定期刷新</li>
 *     <li>music：媒体用户 token（MUSIC_TOKEN，也是 JWT，payload 带 dsid/mid），对应请求头 `Media-User-Token`</li>
 * </ul>
 * </p>
 * @Version 1.0.0
 * @Date 2026/10/28
 * @Created by SQ
 */
public enum AppleTokenType {

    /**
     * 临时 token（dev，JWT，开发者 token）
     */
    TEMP("临时token", "dev",
            "开发者 token（JWT），wrapper 会自动刷新，对应插件配置 plug.apple.token"),

    /**
     * 长期 token（music，媒体用户 token，等同账号权限）
     */
    LONG_TERM("长期token", "music",
            "媒体用户 token（MUSIC_TOKEN），对应插件配置 plug.apple.mediausertoken，歌词必须带，等同于账号权限不要外泄");

    /**
     * 类型名称
     */
    private final String describe;
    /**
     * 在数据卷里对应的节点名（dev / music）
     */
    private final String node;
    /**
     * 说明
     */
    private final String remark;

    AppleTokenType(String describe, String node, String remark) {
        this.describe = describe;
        this.node = node;
        this.remark = remark;
    }

    public String getDescribe() {
        return describe;
    }

    public String getNode() {
        return node;
    }

    public String getRemark() {
        return remark;
    }
}
