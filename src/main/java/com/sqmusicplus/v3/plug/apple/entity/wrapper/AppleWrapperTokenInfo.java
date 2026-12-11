package com.sqmusicplus.v3.plug.apple.entity.wrapper;

import lombok.Data;

import java.io.Serializable;

/**
 * @Classname AppleWrapperTokenInfo
 * @Description 数据卷里解析出的单条 token（dev 为临时 JWT，music 为长期 token）
 * @Version 1.0.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Data
public class AppleWrapperTokenInfo implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * token 类型：临时token（dev，JWT） / 长期token（music）
     */
    private String type;

    /**
     * JWT 签发方，仅 dev token 有值，例如 AMPWeb
     */
    private String iss;

    /**
     * 原始可读过期时间，例如 2026-10-28T11:07:15（剩 3594 秒）
     */
    private String exp;

    /**
     * token 原文
     */
    private String token;

    /**
     * 解析后的过期时间，格式 yyyy-MM-dd HH:mm:ss
     */
    private String expireAt;

    /**
     * 距离过期剩余的秒数，负数代表已过期；无法解析过期时间时为 null
     */
    private Long remainSeconds;

    /**
     * 是否已过期；无法解析过期时间时为 null
     */
    private Boolean expired;
}
