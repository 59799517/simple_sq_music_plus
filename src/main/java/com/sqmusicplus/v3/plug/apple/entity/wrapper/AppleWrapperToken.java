package com.sqmusicplus.v3.plug.apple.entity.wrapper;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * @Classname AppleWrapperToken
 * @Description 从 wrapper-lite 数据卷解析出的 token：临时 token（dev）与长期 token（music）
 * @Version 1.0.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Data
public class AppleWrapperToken implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 是否成功解析出 token
     */
    private boolean ok;

    /**
     * 是否已登录
     */
    private boolean loggedIn;

    /**
     * 临时 token 列表（dev，JWT，约 1 小时过期），已按剩余有效期倒序排列
     */
    private List<AppleWrapperTokenInfo> dev;

    /**
     * 长期 token 列表（music）
     */
    private List<AppleWrapperTokenInfo> music;

    /**
     * 选中的开发者 token，对应请求头 {@code Authorization: Bearer}，也是插件配置 plug.apple.token
     */
    private String devToken;

    /**
     * 选中的媒体用户 token，对应请求头 {@code Media-User-Token}，也是插件配置 plug.apple.mediausertoken
     * <p>歌词等需要用户身份的接口必须带；为空说明数据卷里没有 MUSIC_TOKEN。</p>
     */
    private String mediaUserToken;

    /**
     * 失败原因
     */
    private String error;

    /**
     * 登录态库文件路径（未登录时也返回，便于排查数据卷挂载）
     */
    private String path;

    /**
     * 取可用的临时 token：优先取未过期里剩余时间最久的一条，全部过期时退化为第一条
     *
     * @return 没有 dev token 时返回 null
     */
    public AppleWrapperTokenInfo pickTempToken() {
        if (dev == null || dev.isEmpty()) {
            return null;
        }
        for (AppleWrapperTokenInfo info : dev) {
            if (!Boolean.TRUE.equals(info.getExpired())) {
                return info;
            }
        }
        return dev.get(0);
    }

    /**
     * 取长期 token：music 节点第一条
     *
     * @return 没有 music token 时返回 null
     */
    public AppleWrapperTokenInfo pickLongTermToken() {
        if (music == null || music.isEmpty()) {
            return null;
        }
        return music.get(0);
    }
}
