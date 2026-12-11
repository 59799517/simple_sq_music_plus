package com.sqmusicplus.v3.plug.apple.entity.wrapper;

import lombok.Data;

import java.io.Serializable;

/**
 * @Classname AppleWrapperLoginResult
 * @Description apple 登录结果
 * <p>
 * wrapper-lite 没有登录接口，登录动作只能在它自己的容器里跑 {@code --login 账号:密码}。
 * 后端把账号密码写进共享数据卷（{@code login.request} + {@code wrapper-login.sh}），wrapper-lite 容器的
 * 入口监听会自动执行登录（{@code command} 是那条等价的手动命令，一般用不到），
 * 之后的 2FA 验证码与 token 同步都由后端自动完成。
 * </p>
 * @Version 1.1.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Data
public class AppleWrapperLoginResult implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 本次调用是否正常执行完（true 不代表已登录，登录态看 loggedIn）
     */
    private boolean ok;

    /**
     * 数据卷里是否已有 token（即真正登录成功了）
     */
    private Boolean loggedIn;

    /**
     * wrapper-lite 是否正在等 2FA 验证码（true 时把验证码交给 /apple/verifyCode）
     */
    private Boolean needCode;

    /**
     * 是否有待容器执行的登录命令
     * <p>登录进程只能在 wrapper 自己的容器里启动，后端只能把请求写进数据卷，
     * 所以登录时这里是 true；compose 里的入口监听会自动执行 {@code command}，正常情况下无需人工处理。</p>
     */
    private Boolean needRestart;

    /**
     * 容器内登录脚本的输出（login.log 尾部），登录卡住时用来判断原因（密码错误 / 等验证码 / 找不到二进制）
     */
    private String log;

    /**
     * 提示信息
     */
    private String message;

    /**
     * 手动兜底命令，例如 {@code sh /app/rootfs/data/wrapper-login.sh}（容器入口监听会自动执行，一般不用管）
     */
    private String command;

    /**
     * 失败原因
     */
    private String error;
}
