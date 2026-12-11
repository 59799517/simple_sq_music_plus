package com.sqmusicplus.v3.plug.apple.utils;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.base.entity.SqConfig;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperCodeResult;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperLoginResult;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperStatus;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperToken;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperTokenInfo;
import com.sqmusicplus.v3.plug.apple.enums.AppleKeepMode;
import com.sqmusicplus.v3.plug.apple.enums.AppleTokenType;
import com.sqmusicplus.v3.plug.apple.enums.AppleTranscodeMode;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @Classname AppleWrapperApiUtils
 * @Description apple 登录链路工具（只走数据卷）
 * <p>
 * wrapper-lite 原生只有 /status、/m3u8、/key、/lyrics、/webplayback、/license，没有登录接口；
 * 登录动作只能由容器内的 {@code --login 账号:密码} 完成。sqmusic 与 wrapper-lite 共用同一个数据卷，
 * 所以整条链路都用卷里的文件传递，不需要任何 Docker 控制权：
 * <ul>
 *     <li>登录：写 {@code login.request}（账号:密码）和 {@code wrapper-login.sh}，wrapper-lite 容器的入口监听
 *         发现请求就自己跑 {@code --login ... --code-from-file}（{@link AppleTokenStore#writeLoginRequest}）</li>
 *     <li>验证码：写 {@code 2fa.txt}，脚本里的登录进程自己轮询（{@link AppleTokenStore#writeCode}）</li>
 *     <li>进度：读脚本写的 {@code login.state} / {@code login.log}，判断是在跑、成功还是失败
 *         （{@link AppleTokenStore#readLoginState}）</li>
 *     <li>结果：从 {@code kvs.sqlitedb} / {@code DEV_TOKEN} / {@code MUSIC_TOKEN} 解析 token 并写回配置</li>
 * </ul>
 * 也就是说，前端只提交账号密码：后端把请求和脚本放进数据卷，容器自己执行登录，后端只负责等结果、写回 token，
 * 全程不需要进容器操作（容器在部署侧，后端起不了进程，只能在 compose 里挂入口监听）。
 * 地址统一取 {@code plug.apple.wrapperurl}（即 wrapper-lite 的 12340），
 * 数据卷路径取 {@code plug.apple.wrapperdata}，默认 {@code /wrapper-data}。
 * </p>
 * @Version 1.2.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Slf4j
public class AppleWrapperApiUtils {

    /**
     * 提交验证码后等 token 落盘的最长时间
     */
    private static final long TOKEN_WAIT_SECONDS = 90;

    /**
     * 轮询间隔
     */
    private static final long POLL_MILLIS = 1500;

    /**
     * 提交验证码前，等容器接走 login.request 的最长时间。
     * 容器入口监听每 3 秒扫一次卷，留几倍余量；超过就说明监听没跑，直接报错别让人干等。
     */
    private static final long REQUEST_PICKUP_WAIT_MILLIS = 10000;

    /**
     * 返回给前端的日志尾部长度
     */
    private static final int LOG_TAIL_CHARS = 4000;

    /**
     * 登录日志里「在等 2FA 验证码」的特征
     */
    private static final Pattern TWOFA_HINT = Pattern.compile(
            "(?i)(2fa|two[\\s-]?factor|two[\\s-]?step|verification code|verify code|enter (the )?code"
                    + "|waiting for (a )?code|code required|验证码|双重认证|两步验证)");

    /**
     * 登录日志里「登录失败」的特征（密码错误之类，重试没意义）
     */
    private static final Pattern LOGIN_FAILED = Pattern.compile(
            "(?i)(login failed|failed to login|login error|invalid password|incorrect password"
                    + "|invalid credentials|authentication failed|unable to (log ?in|authenticate)"
                    + "|password is incorrect|invalid username|invalid (2fa )?code|incorrect (2fa )?code"
                    + "|code is (invalid|incorrect)|账号或密码|密码错误|登录失败|验证码(错误|不正确|无效))");

    /**
     * 过期时间形如 2026-10-28T11:07:15（剩 3594 秒）
     */
    private static final Pattern EXPIRE_PATTERN =
            Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})");

    private static final DateTimeFormatter EXPIRE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private AppleWrapperApiUtils() {
    }

    /**
     * 查询服务状态：登录态看数据卷，wrapper-lite 是否可用原生 {@code /status} 探活
     *
     * @return 状态（ok 恒为 true，拿不到的部分留空）
     */
    public static AppleWrapperStatus status() {
        return localStatus(false);
    }

    /**
     * 查询登录态，额外返回是否在等验证码，适合前端轮询
     *
     * @return 登录态（ok 恒为 true）
     */
    public static AppleWrapperStatus loginState() {
        return localStatus(true);
    }

    /**
     * 拼登录态：卷里的 token、脚本执行状态、2fa.txt 是否已写、wrapper-lite 探活结果
     *
     * @param inferNeedsCode 是否按「没登录且在跑/已写验证码」推断在等验证码
     */
    private static AppleWrapperStatus localStatus(boolean inferNeedsCode) {
        AppleWrapperStatus status = new AppleWrapperStatus();
        AppleTokenStore.Tokens tokens = AppleTokenStore.read();
        boolean loggedIn = tokens.hasAny();
        boolean codePending = Files.isRegularFile(AppleTokenStore.codeFile());
        String loginState = AppleTokenStore.readLoginState();
        status.setOk(true);
        status.setLoggedIn(loggedIn);
        status.setTwofaFilePending(codePending);
        status.setLoginState(loginState.isEmpty() ? "idle" : loginState);
        status.setLoginPending(AppleTokenStore.hasLoginRequest());
        status.setLoginFailed(loginState.startsWith("failed"));
        status.setNeedsCode(inferNeedsCode && !loggedIn && (codePending || "running".equals(loginState)));
        status.setDataDir(AppleTokenStore.dataDir().toString());
        status.setCommand(inContainerCommand());
        //登录卡住时（没收到验证码、账号被拒）直接从这里看容器里的真实输出
        status.setLog(AppleTokenStore.readLoginLog(4000));
        List<String> regions = WrapperLiteApiUtils.serviceRegions();
        status.setServiceOk(regions != null);
        status.setRegions(regions == null ? List.of() : regions);
        status.setServiceUrl(WrapperLiteApiUtils.resolveApiUrl());
        return status;
    }

    /**
     * 登录：每次调用都重新准备一次登录，不判断数据卷里是否已有登录态
     * <p>
     * wrapper-lite 没有登录接口，登录进程只能在它自己的容器里起；本服务与它共用同一个数据卷，
     * 所以这里把 {@code login.request}（账号:密码，0600）和 {@code wrapper-login.sh} 写进卷里：
     * wrapper-lite 容器入口挂着监听，几秒内就会自己执行登录，前端不需要做任何操作。
     * 旧库由脚本在登录前原地改名成 {@code .bak}，跑完就是新账号的登录态。
     * </p>
     *
     * @param username Apple 账号，可空（沿用配置）
     * @param password Apple 密码，可空（沿用配置）
     * @return 登录状态与下一步动作
     */
    public static AppleWrapperLoginResult login(String username, String password) {
        return login(username, password, false);
    }

    /**
     * 登录：已登录时直接返回（除非 {@code force=true}），避免重启 / 页面加载时被重复触发
     *
     * @param username Apple 账号，可空
     * @param password Apple 密码，可空
     * @param force    true 表示无条件重新登录（换号、token 失效、想重来）；false 时已有登录态就不再写登录请求
     * @return 登录状态与下一步动作
     */
    public static AppleWrapperLoginResult login(String username, String password, boolean force) {
        AppleWrapperLoginResult result = new AppleWrapperLoginResult();
        result.setOk(true);
        result.setNeedCode(false);
        result.setNeedRestart(false);
        //旧登录态马上会被脚本挪走，这里如实反映「本次登录还没完成」
        result.setLoggedIn(false);

        String savedUser = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_USERNAME);
        String savedPass = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_PASSWORD);
        String user = StringUtils.isNotBlank(username) ? username.trim() : savedUser;
        String pass = StringUtils.isNotBlank(password) ? password.trim() : savedPass;

        //已登录且没有进行中的登录时，不再往卷里写 login.request：
        //前端在页面加载 / 部署后自检时会调一次 login，请求一落盘就会被 wrapper 容器入口接走重新登录，
        //Apple 收到的是全新登录，于是推 2FA 验证码——表现就是「一重启就又要填验证码」。
        //真要换号或重登，显式传 force=true。
        if (!force) {
            boolean pending = AppleTokenStore.hasLoginRequest()
                    || "running".equals(AppleTokenStore.readLoginState());
            if (!pending && AppleTokenStore.read().hasAny()) {
                result.setLoggedIn(true);
                result.setNeedCode(false);
                result.setNeedRestart(false);
                result.setCommand(inContainerCommand());
                result.setMessage("数据卷里已有登录态，无需重新登录（换号或重新登录请传 force=true）");
                log.info("apple 已有登录态，跳过登录请求写入（force=false）");
                return result;
            }
        }

        //确实要登录了才落库：已登录又只改了账号密码时不应该把库里凭据换掉（否则下次登录会对不上）
        if (StringUtils.isNotBlank(username)) {
            saveConfig(SetConfigEnum.PLUG_APPLE_USERNAME, username.trim());
        }
        if (StringUtils.isNotBlank(password)) {
            saveConfig(SetConfigEnum.PLUG_APPLE_PASSWORD, password.trim());
        }

        if (StringUtils.isBlank(user) || StringUtils.isBlank(pass)) {
            result.setOk(false);
            result.setError("还没有可用的 Apple 账号密码：首次登录请在 body 里带上 username / password");
            result.setMessage("首次登录请提交 {\"username\":\"Apple 账号\",\"password\":\"Apple 密码\"}，"
                    + "保存后会写进配置表 plug.apple.username / plug.apple.password，之后空 body 调用即可");
            return result;
        }

        //注意：这里不删 kvs.sqlitedb——容器还在跑，动了会让在跑的服务拿不到库；
        //旧库由脚本在登录前原地 rename 成 .bak，运行中的进程持有旧 inode，不受影响。
        boolean written = AppleTokenStore.writeLoginRequest(user, pass);
        if (!written) {
            result.setOk(false);
            result.setError("写不进数据卷 " + AppleTokenStore.dataDir()
                    + "：检查 plug.apple.wrapperdata 是否指向 wrapper-lite 的同一个数据卷、当前用户是否有写权限");
            result.setMessage(result.getError());
            return result;
        }

        //容器监听会在几秒内自己把登录进程拉起来，不需要人去执行命令，所以这里不再是「需要重启/需要执行」，
        //而是「等验证码」：前端拿到 needCode 就提示用户去收码，收到后调 verifyCode。
        result.setNeedCode(true);
        result.setNeedRestart(false);
        result.setCommand(inContainerCommand());
        result.setMessage("登录请求已交给 wrapper-lite 容器（约 3 秒内自动开始登录）。"
                + "手机/邮箱收到 Apple 验证码后提交到 /api/plug/apple/verifyCode（body: {\"code\":\"...\"}），"
                + "token 会自动同步进配置"
                + (StringUtils.isNotBlank(username) ? "；账号已保存，下次登录可以不传参数" : ""));
        log.info("apple 已重新准备登录请求 {}（账号 {}），容器将自动执行：{}",
                AppleTokenStore.scriptFile(), user, inContainerCommand());
        return result;
    }

    /**
     * 容器内执行登录脚本的命令（数据卷在 wrapper 容器里的路径可用配置项覆盖）
     */
    private static String inContainerCommand() {
        String dataInContainer = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_WRAPPERDATA_IN_CONTAINER);
        if (StringUtils.isBlank(dataInContainer)) {
            dataInContainer = "/app/rootfs/data";
        }
        dataInContainer = dataInContainer.trim().replaceAll("/+$", "");
        return "sh " + dataInContainer + "/" + AppleTokenStore.SCRIPT_FILE;
    }

    /**
     * 提交 2FA 验证码
     * <p>
     * 直接把验证码写进数据卷的 {@code 2fa.txt}（脚本里的 {@code --login --code-from-file} 会自己轮询），
     * 写完轮询 token 与脚本状态，成功后自动把 token 写回配置。
     * </p>
     *
     * @param code 手机收到的验证码（4~8 位数字）
     * @return 提交结果；loginSuccessful=false 表示已写入但还没等到结果
     */
    public static AppleWrapperCodeResult verifyCode(String code) {
        AppleWrapperCodeResult result = new AppleWrapperCodeResult();
        if (StringUtils.isBlank(code)) {
            result.setError("缺少验证码");
            return result;
        }
        String trimmed = code.trim();
        if (!trimmed.matches("\\d{4,8}")) {
            result.setError("验证码应为 4~8 位数字");
            return result;
        }
        //容器监听每 3 秒扫一次卷：刚提交的登录请求可能还没被接走，先等它被吃掉再写码，
        //否则这个码会被随后启动的登录进程当成上一次的旧码忽略掉。
        awaitLoginStarted(REQUEST_PICKUP_WAIT_MILLIS);
        if (AppleTokenStore.read().hasAny()) {
            result.setOk(true);
            result.setLoginSuccessful(true);
            result.setMessage("数据卷里已有登录态，无需再提交验证码");
            return result;
        }
        if (AppleTokenStore.hasLoginRequest()) {
            result.setError("登录请求还没被 wrapper-lite 容器接走（" + AppleTokenStore.REQUEST_FILE
                    + " 还在）：等 2~3 秒再提交一次；容器里没有监听时可手动执行 " + inContainerCommand());
            return result;
        }
        String loginState = AppleTokenStore.readLoginState();
        if (loginState.isEmpty()) {
            result.setError("没有检测到进行中的登录（login.state 为空）：先调 /api/plug/apple/login 提交账号密码");
            return result;
        }
        if (loginState.startsWith("failed")) {
            result.setError("上一次登录已经失败（" + loginState + "）：回界面重新提交账号密码，等容器重新开始登录后再提交验证码");
            return result;
        }
        if (!AppleTokenStore.writeCode(trimmed)) {
            result.setError("写不了验证码文件：" + AppleTokenStore.codeFile()
                    + "，检查 plug.apple.wrapperdata 是否挂载了 wrapper-lite 的数据卷、当前用户是否有写权限");
            return result;
        }
        result.setOk(true);

        Wait wait = awaitLoginResult(TOKEN_WAIT_SECONDS);
        result.setLog(wait.log());
        result.setLoginSuccessful(wait.token() != null);
        if (wait.token() != null) {
            AppleTokenStore.clearCode();
            AppleTokenStore.clearLoginRequest();
            saveToken(wait.token());
            result.setMessage("验证码已提交，登录成功，token 已写入配置");
            return result;
        }
        if (wait.problem() != null) {
            result.setError(wait.problem());
            result.setMessage(wait.problem());
            return result;
        }
        if (wait.failed()) {
            AppleTokenStore.clearCode();
            result.setError("登录失败或验证码被拒，请检查账号密码后重新登录（详细输出见 log）");
            result.setMessage(result.getError());
            return result;
        }
        result.setMessage("验证码已写入 2fa.txt，仍在等待登录结果，稍后用 /api/plug/apple/getLoginStatus 查看");
        return result;
    }

    /**
     * 等容器里的登录真正开始：{@code login.request} 被脚本吃掉，并且 {@code login.state} 已经有值。
     * <p>
     * 用户可能在登录接口刚返回时就提交验证码，这时请求还在卷里没被接走，直接写 {@code 2fa.txt}
     * 会被随后启动的登录进程当成上一次的旧码忽略，表现就是「码输对了还是超时」。
     * </p>
     *
     * @param maxMillis 最多等多久（毫秒）
     */
    private static void awaitLoginStarted(long maxMillis) {
        long deadline = System.currentTimeMillis() + maxMillis;
        while (System.currentTimeMillis() < deadline) {
            if (AppleTokenStore.read().hasAny()) {
                return;
            }
            if (!AppleTokenStore.hasLoginRequest() && !AppleTokenStore.readLoginState().isEmpty()) {
                return;
            }
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * 登录/验证码等待结果
     *
     * @param token   解析到的 token（成功）
     * @param failed  脚本报错或日志里出现登录失败
     * @param problem 明确的卡点（脚本没找到请求文件 / 没找到二进制）
     * @param log     脚本日志尾部
     */
    private record Wait(AppleWrapperToken token, boolean failed, String problem, String log) {
    }

    /**
     * 轮询登录结果：先看数据卷有没有 token，再看脚本的状态文件与日志判断卡在哪一步
     *
     * @param waitSeconds 最多等多久
     */
    private static Wait awaitLoginResult(long waitSeconds) {
        long deadline = System.currentTimeMillis() + waitSeconds * 1000L;
        String logTail = "";
        boolean failed = false;
        String problem = null;
        while (System.currentTimeMillis() < deadline) {
            if (AppleTokenStore.read().hasAny()) {
                return new Wait(getToken(), false, null, AppleTokenStore.readLoginLog(LOG_TAIL_CHARS));
            }
            String state = AppleTokenStore.readLoginState();
            if (state.startsWith("failed")) {
                failed = true;
                logTail = AppleTokenStore.readLoginLog(LOG_TAIL_CHARS);
                break;
            }
            if ("no-request".equals(state)) {
                problem = "容器里的登录脚本没读到 " + AppleTokenStore.REQUEST_FILE
                        + "，请回 /api/plug/apple/login 重新提交账号密码后再执行一次";
                break;
            }
            if ("no-binary".equals(state)) {
                problem = "容器里没找到 wrapper-lite-rootless，可用 WRAPPER_BIN=/实际路径 再执行一次脚本";
                break;
            }
            logTail = AppleTokenStore.readLoginLog(LOG_TAIL_CHARS);
            if (logLoginFailed(logTail)) {
                failed = true;
                break;
            }
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        //再看一眼，避免刚好在最后一次轮询后写完 token
        if (AppleTokenStore.read().hasAny()) {
            return new Wait(getToken(), false, null, logTail);
        }
        return new Wait(null, failed, problem, logTail);
    }

    /**
     * 登录日志里是否出现了「等 2FA 验证码」的提示
     *
     * @param log 脚本日志（login.log）
     * @return 命中返回 true
     */
    static boolean logNeedsTwoFactor(String log) {
        return log != null && !log.isEmpty() && TWOFA_HINT.matcher(log).find();
    }

    /**
     * 登录日志里是否出现了「登录失败」（密码错误等，继续等验证码没有意义）
     *
     * @param log 脚本日志（login.log）
     * @return 命中返回 true
     */
    static boolean logLoginFailed(String log) {
        return log != null && !log.isEmpty() && LOGIN_FAILED.matcher(log).find();
    }

    /**
     * 读取 token：直接解析数据卷的 kvs.sqlitedb
     *
     * @return 临时 token（dev）与长期 token（music）
     */
    public static AppleWrapperToken getToken() {
        AppleWrapperToken token = new AppleWrapperToken();
        token.setPath(AppleTokenStore.kvsFile().toString());
        AppleTokenStore.Tokens local = AppleTokenStore.read();
        if (!local.hasAny()) {
            token.setError(StringUtils.isBlank(local.error()) ? "数据卷里没有 token，可能尚未登录" : local.error());
            return token;
        }
        token.setLoggedIn(true);
        token.setDev(toTokenInfos(local.devTokens(), AppleTokenType.TEMP));
        token.setMusic(toTokenInfos(local.musicTokens(), AppleTokenType.LONG_TERM));
        AppleWrapperTokenInfo temp = token.pickTempToken();
        AppleWrapperTokenInfo longTerm = token.pickLongTermToken();
        token.setDevToken(temp == null ? null : temp.getToken());
        token.setMediaUserToken(longTerm == null ? null : longTerm.getToken());
        if (longTerm == null) {
            log.warn("apple 数据卷里有开发者 token，但没有 MUSIC_TOKEN（媒体用户 token）："
                    + "歌词等需要用户身份的接口会返回 400，确认 wrapper 登录时 refresh_tokens 成功，"
                    + "或到 {} 下检查 DEV_TOKEN / MUSIC_TOKEN 文件", AppleTokenStore.dataDir());
        }
        token.setOk(true);
        return token;
    }

    /**
     * 把 token 写回插件配置：临时 token → plug.apple.token，长期 token → plug.apple.mediausertoken
     *
     * @param token {@link #getToken} 的结果
     * @return 是否至少写入成功一项
     */
    public static boolean saveToken(AppleWrapperToken token) {
        if (token == null || !token.isOk()) {
            return false;
        }
        boolean saved = false;
        AppleWrapperTokenInfo temp = token.pickTempToken();
        if (temp != null && StringUtils.isNotBlank(temp.getToken())) {
            saved |= saveConfig(SetConfigEnum.PLUG_APPLE_TOKEN, temp.getToken().trim());
        }
        AppleWrapperTokenInfo longTerm = token.pickLongTermToken();
        if (longTerm != null && StringUtils.isNotBlank(longTerm.getToken())) {
            saved |= saveConfig(SetConfigEnum.PLUG_APPLE_MEDIAUSERTOKEN, longTerm.getToken().trim());
        }
        return saved;
    }

    // ---------------------------------------------------------------- 内部实现

    /**
     * 数据卷里解析出的 token 列表转实体，JWT 会解析出 iss/exp（两类 token 现在都可能是 JWT）
     */
    private static List<AppleWrapperTokenInfo> toTokenInfos(List<String> tokens, AppleTokenType type) {
        List<AppleWrapperTokenInfo> infos = new ArrayList<>();
        if (tokens == null || tokens.isEmpty()) {
            return infos;
        }
        for (String token : tokens) {
            if (StringUtils.isBlank(token)) {
                continue;
            }
            AppleWrapperTokenInfo info = new AppleWrapperTokenInfo();
            info.setType(type.getDescribe());
            info.setToken(token.trim());
            info.setIss(jwtField(token, "iss"));
            info.setExp(jwtExp(token));
            fillExpire(info);
            infos.add(info);
        }
        infos.sort(Comparator.comparing(
                (AppleWrapperTokenInfo info) -> info.getRemainSeconds() == null ? Long.MIN_VALUE : info.getRemainSeconds())
                .reversed());
        return infos;
    }

    /**
     * 解出 JWT 的 payload 部分（base64url）
     */
    private static String jwtPayload(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) {
                return "";
            }
            String payload = parts[1];
            byte[] raw = Base64.getUrlDecoder().decode(payload + "=".repeat((4 - payload.length() % 4) % 4));
            return new String(raw, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String jwtField(String jwt, String field) {
        try {
            JSONObject payload = JSON.parseObject(jwtPayload(jwt));
            return payload == null ? null : payload.getString(field);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * JWT 的 exp 转成「yyyy-MM-dd HH:mm:ss（剩 N 秒）」格式
     */
    private static String jwtExp(String jwt) {
        try {
            JSONObject payload = JSON.parseObject(jwtPayload(jwt));
            if (payload == null || payload.getLong("exp") == null) {
                return null;
            }
            long exp = payload.getLongValue("exp");
            LocalDateTime expireAt = LocalDateTime.ofInstant(Instant.ofEpochSecond(exp), ZoneId.systemDefault());
            long left = exp - Instant.now().getEpochSecond();
            return expireAt.format(EXPIRE_FORMATTER) + (left > 0 ? "（剩 " + left + " 秒）" : "（已过期 " + (-left) + " 秒）");
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 从「2026-10-28T11:07:15（剩 3594 秒）」里解析出过期时间与剩余秒数
     */
    private static void fillExpire(AppleWrapperTokenInfo info) {
        Matcher matcher = EXPIRE_PATTERN.matcher(StringUtils.defaultString(info.getExp()));
        if (!matcher.find()) {
            return;
        }
        try {
            LocalDateTime expireAt = LocalDateTime.of(
                    Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3)),
                    Integer.parseInt(matcher.group(4)),
                    Integer.parseInt(matcher.group(5)),
                    Integer.parseInt(matcher.group(6)));
            long remain = Duration.between(LocalDateTime.now(), expireAt).getSeconds();
            info.setExpireAt(expireAt.format(EXPIRE_FORMATTER));
            info.setRemainSeconds(remain);
            info.setExpired(remain <= 0);
        } catch (Exception e) {
            log.debug("apple token 过期时间解析失败：{}", info.getExp());
        }
    }

    /**
     * 确保 apple 相关配置项在配置表里存在
     * <p>账号密码要落库（登录接口不传参时直接取），下载保留方式要给设置页显示，
     * 所以启动时先把行建好，用户不调接口也能在设置里填；应用侧不需要手动写 SQL。</p>
     */
    public static void ensureAppleConfigs() {
        ensureConfig(SetConfigEnum.PLUG_APPLE_USERNAME);
        ensureConfig(SetConfigEnum.PLUG_APPLE_PASSWORD);
        ensureConfig(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE);
        ensureConfig(SetConfigEnum.PLUG_APPLE_DOWNLOAD_TRANSCODE);
        migrateLegacyKeepMode();
        removeObsoleteConfig(DOWNLOAD_PATH_KEY);
    }

    /**
     * 一次性把历史默认「仅原始文件」升级成「仅转码文件」
     * <p>旧默认值 {@code original} 是"什么都不转"，用户选了 flac/mp3 也没用（保留方式优先），
     * 结果下载回来永远是 m4a。新默认是 {@code transcoded}，但已经落库的 {@code original}
     * 不会被改写，所以这里带一个隐藏标记行做一次性迁移：</p>
     * <ul>
     *     <li>标记存在 → 用户已经见过新版本，尊重他后来手动改的值，不再动</li>
     *     <li>标记不存在且值还是 {@code original} → 迁到 {@code transcoded}，并打日志说明</li>
     * </ul>
     */
    private static void migrateLegacyKeepMode() {
        try {
            if (SqConfigCache.getSqConfig(FORMAT_MIGRATED_KEY) != null) {
                return;
            }
            SqConfig keep = SqConfigCache.getSqConfig(SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE);
            String current = keep == null ? null : keep.getConfigValue();
            if (keep != null && AppleKeepMode.ORIGINAL.getValue().equalsIgnoreCase(
                    current == null ? "" : current.trim())) {
                SqConfigCache.updateConfigToDb(keep.getConfigKey(), AppleKeepMode.TRANSCODED.getValue());
                log.info("apple 下载保留方式 {}: 「仅原始文件」→「仅转码文件」，此后按 {} 落盘 flac/mp3"
                                + "（想继续要 m4a 请在设置页改回「仅原始文件（不转码）」）",
                        SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE.getKey(),
                        SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_DOWNLOAD_TRANSCODE));
            }
            SqConfig marker = new SqConfig();
            marker.setConfigKey(FORMAT_MIGRATED_KEY);
            marker.setConfigName("apple 下载格式迁移标记（内部，勿删）");
            marker.setConfigValue("1");
            marker.setConfigType("input");
            marker.setConfigShow(0);
            marker.setConfigNullCheck(0);
            marker.setConfigDisabled(1);
            SqConfigCache.addConfigToDb(marker);
        } catch (Exception e) {
            log.warn("apple 下载格式迁移失败（不影响下载）：{}", e.toString());
        }
    }

    /**
     * 下载格式迁移标记的配置 key
     * <p>不放进 {@link SetConfigEnum}：它是内部标记，不该出现在设置页，也不该被业务读。</p>
     */
    private static final String FORMAT_MIGRATED_KEY = "plug.apple.download.format.migrated";

    /**
     * 已废弃的 apple 下载目录配置 key
     * <p>wrapper 不负责下载，单独配目录没有意义，下载位置统一用 {@code system.download.path}；
     * 这个常量只用于启动时清掉历史遗留的配置行。</p>
     */
    private static final String DOWNLOAD_PATH_KEY = "plug.apple.download.path";

    /**
     * 清掉历史遗留 / 已废弃的配置行，避免设置页里留下一个不生效的选项
     *
     * @param configKey 已废弃的配置 key
     */
    private static void removeObsoleteConfig(String configKey) {
        try {
            if (SqConfigCache.getSqConfig(configKey) == null) {
                return;
            }
            SqConfigCache.removeCacheAndDBbSqConfig(configKey);
            log.info("apple 已废弃配置 {} 已移除", configKey);
        } catch (Exception e) {
            log.warn("apple 清理废弃配置 {} 失败：{}", configKey, e.toString());
        }
    }

    private static void ensureConfig(SetConfigEnum configEnum) {
        String type = configTypeOf(configEnum);
        String key = configEnum.getKey();
        String defaultValue = defaultValueOf(configEnum);
        try {
            SqConfig existing = SqConfigCache.getSqConfig(configEnum);
            if (existing != null) {
                //老数据可能是按分类写的 "plug"，设置页保存会报「请输入正确的类型」，这里顺手修正
                if (!isWidgetType(existing.getConfigType())) {
                    SqConfigCache.updateConfigTypeToDb(key, type);
                    log.info("apple {} 配置类型 {} 不是可编辑控件，已修正为 {}",
                            key, existing.getConfigType(), type);
                }
                //选择型配置必须有选项，否则设置页下拉框是空的
                if ("select".equals(type) && StringUtils.isBlank(existing.getConfigOptions())) {
                    SqConfigCache.updateConfigOptionsToDb(key, optionsOf(configEnum));
                    log.info("apple {} 配置选项已补全", key);
                }
                return;
            }
            SqConfig sqConfig = new SqConfig();
            sqConfig.setConfigKey(key);
            sqConfig.setConfigName(configEnum.getDescribe());
            sqConfig.setConfigValue(defaultValue);
            sqConfig.setConfigType(type);
            sqConfig.setConfigOptions("select".equals(type) ? optionsOf(configEnum) : null);
            sqConfig.setConfigShow(1);
            sqConfig.setConfigNullCheck(1);
            sqConfig.setConfigDisabled(0);
            SqConfigCache.addConfigToDb(sqConfig);
            log.info("apple {} 配置已初始化（默认值 {}，可在设置页修改）", key, defaultValue);
        } catch (Exception e) {
            log.warn("apple 初始化配置 {} 失败：{}", key, e.toString());
        }
    }

    /**
     * 新配置行的默认值：保留方式默认「仅转码文件」——用户要的是 flac/mp3，
     * 只有苹果生态才吃 m4a；转码格式默认「自动」（无损→flac、有损→mp3）
     */
    private static String defaultValueOf(SetConfigEnum configEnum) {
        if (configEnum == SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE) {
            return AppleKeepMode.TRANSCODED.getValue();
        }
        if (configEnum == SetConfigEnum.PLUG_APPLE_DOWNLOAD_TRANSCODE) {
            return AppleTranscodeMode.AUTO.getValue();
        }
        return "";
    }

    /**
     * 选择型配置的下拉选项
     *
     * @param configEnum 配置项
     * @return JSON 数组文本；非选择型返回 null
     */
    private static String optionsOf(SetConfigEnum configEnum) {
        if (configEnum == SetConfigEnum.PLUG_APPLE_DOWNLOAD_KEEP_MODE) {
            return AppleKeepMode.optionsJson();
        }
        if (configEnum == SetConfigEnum.PLUG_APPLE_DOWNLOAD_TRANSCODE) {
            return AppleTranscodeMode.optionsJson();
        }
        return null;
    }

    /**
     * 设置页能识别的控件类型（见 ConfigController#configCheck）
     */
    private static boolean isWidgetType(String type) {
        return "number".equals(type) || "input".equals(type) || "path".equals(type)
                || "password".equals(type) || "boolean".equals(type) || "select".equals(type);
    }

    /**
     * 配置行落库时的控件类型
     * <p>不能直接用 {@code configEnum.getType()}：那是分类（system / plug），而设置页的
     * {@code /updateConfig} 会按控件类型校验，拿到 "plug" 会直接报「请输入正确的类型」。</p>
     */
    private static String configTypeOf(SetConfigEnum configEnum) {
        String key = configEnum.getKey();
        if (key.endsWith(".password") || key.endsWith(".token") || key.endsWith(".mediausertoken")
                || key.endsWith("cookie")) {
            return "password";
        }
        if (key.endsWith(".path")) {
            return "path";
        }
        if (key.endsWith(".keepmode") || key.endsWith(".transcode")) {
            return "select";
        }
        return "input";
    }

    /**
     * 写入插件配置：配置行不存在时补一行，存在则直接更新
     */
    private static boolean saveConfig(SetConfigEnum configEnum, String value) {
        try {
            SqConfig existing = SqConfigCache.getSqConfig(configEnum);
            if (existing == null) {
                SqConfig sqConfig = new SqConfig();
                sqConfig.setConfigKey(configEnum.getKey());
                sqConfig.setConfigName(configEnum.getDescribe());
                sqConfig.setConfigValue(value);
                sqConfig.setConfigType(configTypeOf(configEnum));
                sqConfig.setConfigShow(1);
                sqConfig.setConfigNullCheck(1);
                sqConfig.setConfigDisabled(0);
                SqConfigCache.addConfigToDb(sqConfig);
                log.info("apple {} 配置不存在已自动新增", configEnum.getKey());
                return true;
            }
            if (value.equals(existing.getConfigValue())) {
                return true;
            }
            SqConfigCache.updateConfigToDb(configEnum, value);
            return true;
        } catch (Exception e) {
            log.error("apple 配置写入失败：{}", configEnum.getKey(), e);
            return false;
        }
    }
}
