package com.sqmusicplus.v3.plug.apple.entity.wrapper;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * @Classname AppleWrapperStatus
 * @Description apple 插件状态：wrapper-lite 是否可达（`GET /status`）+ 数据卷里的登录态
 * <p>
 * 登录态、验证码、登录进度都来自 sqmusic 挂载的 wrapper-lite 数据卷，
 * 不依赖 Docker 控制权：{@code kvs.sqlitedb} / {@code DEV_TOKEN} / {@code MUSIC_TOKEN} 判断是否已登录，
 * {@code login.state} 判断容器里的登录脚本跑到哪一步，{@code 2fa.txt} 判断是否已提交验证码。
 * </p>
 * @Version 1.1.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Data
public class AppleWrapperStatus implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 本插件是否正常产出状态（保留字段，恒为 true）
     */
    private boolean ok;

    /**
     * 是否已登录（数据卷里能解析到 token）
     */
    private boolean loggedIn;

    /**
     * 是否正停在「等验证码」这一步（需要提交 2FA 验证码）
     */
    private boolean needsCode;

    /**
     * 是否有残留的 2fa.txt（登录失败或未提交时会残留）
     */
    private boolean twofaFilePending;

    /**
     * 容器内登录脚本的状态：idle（没跑过）/ running / ok / failed:退出码 / no-request / no-binary
     */
    private String loginState;

    /**
     * 是否已提交账号密码但容器里还没执行登录命令（login.request 还在）
     */
    private boolean loginPending;

    /**
     * 登录是否失败（loginState 以 failed 开头）
     */
    private boolean loginFailed;

    /**
     * 需要在 wrapper-lite 容器里执行的登录命令（loginPending=true 时用）
     */
    private String command;

    /**
     * wrapper-lite 接口是否可达
     */
    private boolean serviceOk;

    /**
     * wrapper-lite 接口地址
     */
    private String serviceUrl;

    /**
     * wrapper-lite 报告的可服务地区（`GET /status` 的 regions，服务不可达时为空）
     */
    private List<String> regions;

    /**
     * 登录态目录（wrapper 数据卷在本服务里的挂载路径）
     */
    private String dataDir;

    /**
     * 容器内登录脚本的日志尾部（login.log），排查「没收到验证码」「账号被拒」时直接看这里
     */
    private String log;

    /**
     * 失败原因
     */
    private String error;
}
