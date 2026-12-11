package com.sqmusicplus.v3.plug.apple.entity.wrapper;

import lombok.Data;

import java.io.Serializable;

/**
 * @Classname AppleWrapperCodeResult
 * @Description 提交 Apple 2FA 验证码的结果（验证码写入数据卷的 2fa.txt，由容器内的登录进程读取）
 * @Version 1.0.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Data
public class AppleWrapperCodeResult implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 验证码是否写入成功
     */
    private boolean ok;

    /**
     * 登录是否成功；null 表示验证码已写入但 60 秒内还没等到结果
     */
    private Boolean loginSuccessful;

    /**
     * 提示信息
     */
    private String message;

    /**
     * 失败原因
     */
    private String error;

    /**
     * 容器内登录脚本的日志尾部（login.log）
     */
    private String log;
}
