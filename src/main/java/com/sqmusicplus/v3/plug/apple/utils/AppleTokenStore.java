package com.sqmusicplus.v3.plug.apple.utils;

import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @Classname AppleTokenStore
 * @Description wrapper-lite 数据卷直连
 * <p>
 * wrapper-lite 不提供登录 / token 接口，这些状态都落在它的数据卷里，所以 sqmusic 只要把
 * 同一个卷挂进来就能读写：
 * <ul>
 *     <li>登录请求：卷根目录的 {@code login.request}（账号:密码）+ {@code wrapper-login.sh}，
 *         在 wrapper 容器里执行一次脚本就会跑 {@code --login}</li>
 *     <li>2FA 验证码：卷根目录的 {@code 2fa.txt}，登录进程带 {@code --code-from-file} 时轮询这个文件</li>
 *     <li>登录进度：脚本写的 {@code login.state}（running / ok / failed:code）与 {@code login.log}</li>
 *     <li>登录态：{@code mpl_db/kvs.sqlitedb}（SQLite，实测就在数据卷根目录下）</li>
 * </ul>
 * token 从 kvs 全表文本和卷里的 {@code DEV_TOKEN} / {@code MUSIC_TOKEN} 文件里取：两个文件按文件名定类型；
 * kvs 里的 JWT 按 payload 区分——带 {@code dsid}/{@code mid} 的是长期 token（music，即 media-user-token），
 * 只有 iss/iat/exp 的是临时 token（dev）。旧的「JWT=dev，60 位 base64=music」规则会把 MUSIC_TOKEN 误判成 dev。
 * 读之前会把库连同 {@code -wal} / {@code -shm} 复制到临时目录，不会锁住 wrapper 正在写的库。
 * </p>
 * @Version 1.0.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Slf4j
public final class AppleTokenStore {

    /**
     * kvs.sqlitedb 相对数据卷根目录的位置
     * <p>
     * launcher 的 {@code --base-dir} 就是数据卷本身，所以 {@code adi.pb}、{@code ANDROID_ID}、
     * {@code mpl_db/}、{@code 2fa.txt} 全部平铺在卷根，库文件即 {@code <卷根>/mpl_db/kvs.sqlitedb}。
     * 早前按 android 应用私有目录拼出来的深层路径是错的，会把「库存在」判成「没登录」。
     */
    private static final String KVS_RELATIVE = "mpl_db/kvs.sqlitedb";

    /**
     * 旧版 launcher 或别的 base-dir 下的库位置，主路径不存在时兜底
     */
    private static final String KVS_RELATIVE_LEGACY = "data/data/com.apple.android.music/files/mpl_db/kvs.sqlitedb";

    /**
     * 验证码文件名，wrapper 从数据卷根目录读
     */
    private static final String CODE_FILE = "2fa.txt";

    /**
     * wrapper 登录成功后在数据卷根目录落盘的 token 文件（kvs.sqlitedb 之外的第二来源，读取时做兜底）
     */
    private static final String DEV_TOKEN_FILE = "DEV_TOKEN";

    private static final String MUSIC_TOKEN_FILE = "MUSIC_TOKEN";

    /**
     * 容器内登录脚本（后端写进数据卷，用户在 wrapper 容器里执行一次）
     */
    public static final String SCRIPT_FILE = "wrapper-login.sh";

    /**
     * 容器内登录请求文件，内容 {@code 账号:密码}
     */
    public static final String REQUEST_FILE = "login.request";

    /**
     * 容器内登录脚本写的执行状态文件
     */
    public static final String LOGIN_STATE_FILE = "login.state";

    /**
     * 容器内登录脚本写的执行日志
     */
    public static final String LOGIN_LOG_FILE = "login.log";

    /**
     * 容器内登录脚本的资源路径（jar 内 apple/wrapper-login.sh，写进数据卷后在 wrapper 容器里执行一次）
     */
    private static final String SCRIPT_RESOURCE = "/apple/wrapper-login.sh";

    /**
     * 脚本内容缓存，避免每次登录都读一遍 jar 资源
     */
    private static volatile String loginScriptCache;


    private static final String ENV_DATA_DIR = "APPLE_WRAPPER_DATA_DIR";

    /**
     * 未配置时的默认挂载路径（compose 里建议挂到 /wrapper-data）
     */
    private static final String DEFAULT_DATA_DIR = "/wrapper-data";

    /**
     * 临时 token 是 Apple 签发的 JWT
     */
    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");

    /**
     * 长期 token 形如 60 位以上的 base64 / url-safe base64
     */
    private static final Pattern LONG_TOKEN = Pattern.compile("[A-Za-z0-9+/=_-]{60,}");

    /**
     * 登录是否还在进行的判定窗口
     * <p>脚本里 2FA 验证码只等 60 秒，超过这个时间 {@code login.state} 还停在 running，
     * 就是上次进程被杀（容器重启 / 服务重启）留下的残影，不能再当真。</p>
     */
    private static final long ACTIVE_LOGIN_MILLIS = 180_000L;

    /**
     * 登录完成（成功或放弃）后的空闲状态，脚本自己也写这个值
     */
    private static final String STATE_IDLE = "idle";

    /**
     * 登录被重启打断，需要用户重新提交账号密码
     */
    private static final String STATE_INTERRUPTED = "interrupted";

    /**
     * 按库文件（大小 + 修改时间）缓存解析结果，避免轮询时反复打开 SQLite
     */
    private static volatile Cached cached;

    private AppleTokenStore() {
    }

    /**
     * token 解析结果，devTokens 为临时 token，musicTokens 为长期 token
     */
    public record Tokens(List<String> devTokens, List<String> musicTokens, String error) {

        public boolean hasAny() {
            return !devTokens.isEmpty() || !musicTokens.isEmpty();
        }
    }

    private record Cached(Path file, long size, long modified, Tokens tokens) {
    }

    /**
     * wrapper-lite 数据目录：数据库配置 → 环境变量 → 默认 /wrapper-data
     */
    public static Path dataDir() {
        String dir = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_APPLE_WRAPPERDATA);
        if (dir == null || dir.isBlank()) {
            dir = System.getenv(ENV_DATA_DIR);
        }
        if (dir == null || dir.isBlank()) {
            dir = DEFAULT_DATA_DIR;
        }
        return Paths.get(dir.trim());
    }

    /**
     * 登录态库文件：优先 {@code <卷根>/mpl_db/kvs.sqlitedb}，不存在时退回旧的深层路径
     */
    public static Path kvsFile() {
        Path base = dataDir();
        Path current = base.resolve(KVS_RELATIVE);
        if (Files.isRegularFile(current)) {
            return current;
        }
        Path legacy = base.resolve(KVS_RELATIVE_LEGACY);
        return Files.isRegularFile(legacy) ? legacy : current;
    }

    /**
     * 验证码文件
     */
    public static Path codeFile() {
        return dataDir().resolve(CODE_FILE);
    }

    /**
     * 是否已经有登录态库
     */
    public static boolean loggedIn() {
        return Files.isRegularFile(kvsFile());
    }

    /**
     * 读取 token：kvs.sqlitedb + 数据卷里的 DEV_TOKEN / MUSIC_TOKEN 文件
     * <p>两个 token 文件是<b>按文件名定类型</b>的，不能再拿去做正则猜：wrapper 登录成功后
     * 写的 DEV_TOKEN 和 MUSIC_TOKEN 都是 JWT（MUSIC_TOKEN 的 payload 带 dsid/mid），
     * 老的「JWT=dev、60 位 base64=music」规则会把 MUSIC_TOKEN 也丢进 dev，
     * 于是 music 永远为空、mediausertoken 永远写不进配置，歌词接口就会 400。</p>
     *
     * @return 解析结果；两处都没有时带 error 与空列表
     */
    public static Tokens read() {
        Tokens fromDb = readDatabase();
        TokenFiles files = readTokenFiles();
        if (files.isEmpty()) {
            return fromDb;
        }
        List<String> dev = merge(fromDb.devTokens(), files.dev());
        List<String> music = merge(fromDb.musicTokens(), files.music());
        //同一个串两边都有时以文件类型为准：MUSIC_TOKEN 不能留在 dev 里被当成 Bearer
        dev.removeAll(music);
        if (dev.isEmpty() && music.isEmpty()) {
            return new Tokens(List.of(), List.of(), "数据卷里没有可用 token");
        }
        return new Tokens(dev, music, null);
    }

    private static List<String> merge(List<String> first, List<String> second) {
        Set<String> set = new LinkedHashSet<>();
        if (first != null) {
            set.addAll(first);
        }
        if (second != null) {
            set.addAll(second);
        }
        return new ArrayList<>(set);
    }

    /**
     * 启动时清理上次进程留下的登录残留，保证「重启不会自己发起 wrapper 登录、也不会弹验证码框」
     * <p>
     * 关键在 {@code login.request}：wrapper-lite 容器的入口监听只认这一个文件，卷里一出现就执行
     * {@code --login 账号:密码 --code-from-file}。上次登录如果没被接走（服务先被杀掉），或者登录
     * 成功了但文件没来得及删，这个文件就会一直躺在卷里，容器一重启就当成新登录跑一遍 —— Apple 那边
     * 收到的是一次全新的登录请求，于是推 2FA 验证码，表现就是「部署重启后又要填验证码」。
     * </p>
     * <p>处理规则：</p>
     * <ul>
     *     <li>残留的 {@code login.request} 一律删除，重启后要登录必须由用户在界面上重新提交</li>
     *     <li>没有进行中的登录时，残留的 {@code 2fa.txt} 一并删掉（旧验证码只会让下一次登录报验证码错误）</li>
     *     <li>{@code login.state} 停在 running 但已经超过 {@link #ACTIVE_LOGIN_MILLIS}：改成
     *         {@code idle}（已登录）或 {@code interrupted}（没登录），否则状态接口会一直让前端弹验证码框</li>
     *     <li>没登录、主库或主 token 缺失但存在 {@code .bak}：把被中断前的登录态还原回来，
     *         避免为了拿回本来还有效的登录态又去登录一次</li>
     * </ul>
     *
     * @return 处理结果描述（用于打日志），数据卷不可用时返回原因
     */
    public static String cleanupLoginArtifacts() {
        Path dir = dataDir();
        if (!Files.isDirectory(dir)) {
            return "数据目录不存在（" + dir + "），跳过清理";
        }
        List<String> actions = new ArrayList<>();
        try {
            boolean loggedIn = read().hasAny();
            //先把被中断登录挪走的旧登录态还原，否则会把「其实还登录着」判成未登录，又引导用户去验证码
            if (!loggedIn) {
                List<String> restored = restoreBackups(dir);
                if (!restored.isEmpty()) {
                    actions.addAll(restored);
                    loggedIn = read().hasAny();
                }
            }
            String state = readLoginState();
            Path stateFile = dir.resolve(LOGIN_STATE_FILE);
            boolean running = "running".equals(state);
            //running 还新鲜、又确实没登录，才认为登录真的在进行中，这时不能动 2fa.txt
            boolean active = running && !loggedIn && ageMillis(stateFile) <= ACTIVE_LOGIN_MILLIS;

            if (Files.deleteIfExists(dir.resolve(REQUEST_FILE))) {
                actions.add("已删除残留 " + REQUEST_FILE + "（重启不再自动登录）");
            }
            if (!active && Files.deleteIfExists(codeFile())) {
                actions.add("已删除残留 " + CODE_FILE);
            }
            if (running && !active) {
                writeText(stateFile, loggedIn ? STATE_IDLE : STATE_INTERRUPTED);
                actions.add("login.state: running → " + (loggedIn ? STATE_IDLE : STATE_INTERRUPTED));
            }
        } catch (Exception e) {
            log.warn("apple 启动清理登录残留失败：{}", e.toString());
            return "清理失败：" + e;
        }
        return actions.isEmpty() ? "无残留" : String.join("；", actions);
    }

    /**
     * 把被中断登录挪走的库 / token 文件还原（只在主文件缺失时做，避免覆盖新登录写出的登录态）
     */
    private static List<String> restoreBackups(Path dir) {
        List<String> actions = new ArrayList<>();
        Path kvs = kvsFile();
        restoreIfMissing(Paths.get(kvs + ".bak"), kvs, actions);
        for (String name : new String[]{DEV_TOKEN_FILE, MUSIC_TOKEN_FILE}) {
            restoreIfMissing(dir.resolve(name + ".bak"), dir.resolve(name), actions);
        }
        return actions;
    }

    private static void restoreIfMissing(Path backup, Path target, List<String> actions) {
        if (!Files.isRegularFile(backup) || Files.exists(target)) {
            return;
        }
        try {
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            Files.move(backup, target, StandardCopyOption.REPLACE_EXISTING);
            actions.add("已还原 " + target.getFileName());
        } catch (IOException e) {
            log.warn("apple 还原 {} 失败：{}", backup, e.toString());
        }
    }

    /**
     * 文件多久没被改过（毫秒）；文件不存在或读不到时返回 {@link Long#MAX_VALUE}，按「早就过期」处理
     */
    private static long ageMillis(Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                return Long.MAX_VALUE;
            }
            return System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return Long.MAX_VALUE;
        }
    }

    private static void writeText(Path file, String text) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, text + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("apple 写 {} 失败：{}", file, e.toString());
        }
    }

    /**
     * 按文件名分好类的 token 文件内容
     */
    private record TokenFiles(List<String> dev, List<String> music) {
        boolean isEmpty() {
            return dev.isEmpty() && music.isEmpty();
        }
    }

    /**
     * 只读 kvs.sqlitedb（按库文件版本缓存）
     */
    private static Tokens readDatabase() {
        Path file = kvsFile();
        if (!Files.isRegularFile(file)) {
            return new Tokens(List.of(), List.of(), "kvs.sqlitedb 不存在（" + file + "），尚未登录或数据卷未挂载");
        }
        try {
            long size = Files.size(file);
            long modified = Files.getLastModifiedTime(file).toMillis();
            Cached hit = cached;
            if (hit != null && file.equals(hit.file) && hit.size == size && hit.modified == modified) {
                return hit.tokens;
            }
            Tokens tokens = load(file);
            cached = new Cached(file, size, modified, tokens);
            return tokens;
        } catch (Exception e) {
            log.warn("apple kvs.sqlitedb 解析失败：{}", e.toString());
            return new Tokens(List.of(), List.of(), "kvs.sqlitedb 解析失败：" + e);
        }
    }

    /**
     * 写验证码到 2fa.txt（不能带换行，wrapper 按原文读取）
     *
     * @param code 4~8 位数字
     * @return 写入成功返回 true；数据卷没挂载或没权限时返回 false
     */
    public static boolean writeCode(String code) {
        try {
            Path file = codeFile();
            Files.createDirectories(dataDir());
            Files.writeString(file, code, StandardCharsets.UTF_8);
            log.info("apple 验证码已写入 {}，等待 wrapper 登录", file);
            return true;
        } catch (Exception e) {
            log.warn("apple 验证码写入失败（数据卷是否挂载到 {}？）：{}", dataDir(), e.toString());
            return false;
        }
    }

    /**
     * 登录完成后清掉验证码文件，避免下次误读
     */
    public static void clearCode() {
        try {
            Files.deleteIfExists(codeFile());
        } catch (IOException e) {
            log.debug("apple 清理 2fa.txt 失败：{}", e.toString());
        }
    }

    /**
     * 登录入口：把账号密码和登录脚本写进数据卷
     * <p>
     * wrapper-lite 的登录进程只能起在它自己的容器里，而本服务与它共用同一个数据卷，
     * 所以用「卷里放请求文件」的方式把参数递进去：sqmusic 写 {@code login.request}（内容 {@code 账号:密码}）
     * 和 {@code wrapper-login.sh}，用户在 wrapper 容器里执行一次
     * {@code sh <数据卷>/wrapper-login.sh} 就会跑 {@code --login 账号:密码 --code-from-file}。
     * 之后 2FA 验证码、token 同步都还是后端自动做。
     * </p>
     *
     * @param username Apple 账号
     * @param password Apple 密码
     * @return 文件是否写成功（数据卷没挂载或无权限时 false）
     */
    public static boolean writeLoginRequest(String username, String password) {
        try {
            Path dir = dataDir();
            Files.createDirectories(dir);
            //容器里的 /bin/sh 是 dash：脚本一旦带 CRLF，第一行可执行语句就会报
            //"set: Illegal option -" 然后整段不执行，所以这里强制转回 LF
            Files.writeString(dir.resolve(SCRIPT_FILE), normalizeLineEnding(loginScript()), StandardCharsets.UTF_8);
            Path request = dir.resolve(REQUEST_FILE);
            Files.writeString(request, normalizeLineEnding(username + ":" + password), StandardCharsets.UTF_8);
            try {
                //密码只给容器内 root 读
                Files.setPosixFilePermissions(request, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            } catch (Exception ignored) {
                //Windows 等不支持 posix 权限的文件系统忽略即可
            }
            Files.deleteIfExists(dir.resolve(LOGIN_STATE_FILE));
            //上一次残留的验证码先清掉，免得上一次登录的码被这次 --login 立刻读走
            Files.deleteIfExists(dir.resolve(CODE_FILE));
            //旧登录留下的 token 文件先挪开，否则轮询会读到上一次的 token，误判成已登录
            for (String name : new String[]{DEV_TOKEN_FILE, MUSIC_TOKEN_FILE}) {
                Path stale = dir.resolve(name);
                if (Files.isRegularFile(stale)) {
                    Files.move(stale, dir.resolve(name + ".bak"), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            log.info("apple 已写入容器内登录请求 {}", request);
            return true;
        } catch (Exception e) {
            log.warn("apple 登录请求写入失败（数据卷是否挂载到 {}？）：{}", dataDir(), e.toString());
            return false;
        }
    }

    /**
     * 清掉容器内登录请求（登录成功后调用，避免密码文件长期留在卷里）
     */
    public static void clearLoginRequest() {
        for (String name : new String[]{REQUEST_FILE}) {
            try {
                Files.deleteIfExists(dataDir().resolve(name));
            } catch (IOException e) {
                log.debug("apple 清理 {} 失败：{}", name, e.toString());
            }
        }
    }

    /**
     * 读容器内登录脚本的执行状态：running / ok / failed:<code> / no-request / no-binary
     *
     * @return 状态文本；没有时返回空串
     */
    public static String readLoginState() {
        Path file = dataDir().resolve(LOGIN_STATE_FILE);
        if (!Files.isRegularFile(file)) {
            return "";
        }
        try {
            return Files.readString(file, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * 容器内登录脚本在数据卷里的路径（供提示用户执行）
     */
    public static Path scriptFile() {
        return dataDir().resolve(SCRIPT_FILE);
    }

    /**
     * 是否还有没被脚本消费掉的登录请求（true 表示账号密码已提交、但容器里还没执行登录命令）
     */
    public static boolean hasLoginRequest() {
        return Files.isRegularFile(dataDir().resolve(REQUEST_FILE));
    }

    /**
     * 读容器内登录脚本写的日志（{@code login.log}）尾部
     *
     * @param maxChars 最多返回多少个字符，避免整段日志塞进接口响应
     * @return 日志尾部；文件不存在时返回空串
     */
    public static String readLoginLog(int maxChars) {
        Path file = dataDir().resolve(LOGIN_LOG_FILE);
        if (!Files.isRegularFile(file)) {
            return "";
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (maxChars > 0 && text.length() > maxChars) {
                return text.substring(text.length() - maxChars);
            }
            return text;
        } catch (IOException e) {
            log.debug("apple 读取 login.log 失败：{}", e.toString());
            return "";
        }
    }

    /**
     * 读 jar 里的登录脚本内容；资源缺失时给一个最小脚本，避免往卷里写出空文件
     */
    private static String loginScript() {
        String cached = loginScriptCache;
        if (cached != null) {
            return cached;
        }
        try (InputStream in = AppleTokenStore.class.getResourceAsStream(SCRIPT_RESOURCE)) {
            if (in != null) {
                cached = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                loginScriptCache = cached;
                return cached;
            }
        } catch (IOException e) {
            log.warn("apple 读取登录脚本资源失败：{}", e.toString());
        }
        log.warn("apple 登录脚本资源 {} 缺失，改用内置兜底脚本", SCRIPT_RESOURCE);
        return "#!/bin/sh\necho 'wrapper-login.sh 缺失，请更新 sqmusic' >&2\nexit 1\n";
    }

    /**
     * 把 CRLF / 孤立 CR 统一成 LF
     * <p>
     * 容器里执行脚本用的是 dash（busybox ash 同理），行尾多一个 \r 会让 {@code set -u}
     * 报 {@code Illegal option -}，脚本第一行就挂，登录根本发不出去。所以落盘前一律纠正。
     * </p>
     *
     * @param text 原始文本，可空
     * @return LF 行尾的文本
     */
    static String normalizeLineEnding(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.indexOf('\r') < 0) {
            return text;
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    // ---------------------------------------------------------------- 内部实现

    /**
     * 读 DEV_TOKEN / MUSIC_TOKEN 文件，按文件名分类型
     * <p>wrapper 的 {@code refresh_tokens()} 把这两个文件写在 {@code --base-dir} 下，
     * base-dir 可能是数据卷根，也可能是 {@code data/data/com.apple.android.music}，
     * 所以几个候选目录都探一遍；kvs 还没写完时这两个文件也能提前判断登录成功。</p>
     */
    private static TokenFiles readTokenFiles() {
        List<String> dev = new ArrayList<>();
        List<String> music = new ArrayList<>();
        for (Path dir : tokenFileDirs()) {
            addTokenFile(dir.resolve(DEV_TOKEN_FILE), dev);
            addTokenFile(dir.resolve(MUSIC_TOKEN_FILE), music);
        }
        return new TokenFiles(dev, music);
    }

    private static void addTokenFile(Path file, List<String> target) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8).trim();
            if (!text.isEmpty()) {
                target.add(text);
            }
        } catch (IOException e) {
            log.debug("apple 读取 {} 失败：{}", file, e.toString());
        }
    }

    /**
     * token 文件可能出现的目录：数据卷根、安卓应用私有目录、以及 kvs 所在目录的上两级（base-dir）
     */
    private static List<Path> tokenFileDirs() {
        Set<Path> dirs = new LinkedHashSet<>();
        Path base = dataDir();
        dirs.add(base);
        dirs.add(base.resolve("data/data/com.apple.android.music"));
        dirs.add(base.resolve("rootfs/data/data/com.apple.android.music"));
        Path kvs = kvsFile();
        if (kvs.getParent() != null) {
            //<base>/mpl_db/kvs.sqlitedb → base 才是 token 文件落盘的地方
            dirs.add(kvs.getParent());
            if (kvs.getParent().getParent() != null) {
                dirs.add(kvs.getParent().getParent());
            }
        }
        return new ArrayList<>(dirs);
    }

    private static Tokens load(Path file) throws Exception {
        Path tmpDir = Files.createTempDirectory("apple-kvs");
        try {
            Path copy = tmpDir.resolve("kvs.sqlitedb");
            Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
            for (String suffix : new String[]{"-wal", "-shm"}) {
                Path extra = Paths.get(file + suffix);
                if (Files.isRegularFile(extra)) {
                    try {
                        Files.copy(extra, tmpDir.resolve("kvs.sqlitedb" + suffix), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException ignored) {
                        //wal 拿不到不影响主库读取
                    }
                }
            }
            return build(readAllStrings(copy));
        } finally {
            deleteQuietly(tmpDir);
        }
    }

    /**
     * 把所有表的所有字符串 / 二进制列都读出来，token 混在任意表里
     */
    private static List<String> readAllStrings(Path db) throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath())) {
            List<String> tables = new ArrayList<>();
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("SELECT name FROM sqlite_master WHERE type='table'")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            for (String table : tables) {
                String sql = "SELECT * FROM \"" + table.replace("\"", "\"\"") + "\"";
                try (Statement statement = connection.createStatement();
                     ResultSet rs = statement.executeQuery(sql)) {
                    ResultSetMetaData meta = rs.getMetaData();
                    int columns = meta.getColumnCount();
                    while (rs.next()) {
                        for (int i = 1; i <= columns; i++) {
                            Object value = rs.getObject(i);
                            if (value instanceof byte[] bytes) {
                                String text = new String(bytes, StandardCharsets.UTF_8).replace("\u0000", "").trim();
                                if (!text.isEmpty()) {
                                    out.add(text);
                                }
                            } else if (value instanceof String text) {
                                String trimmed = text.trim();
                                if (!trimmed.isEmpty()) {
                                    out.add(trimmed);
                                }
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * 按规则把文本分成 dev / music 两类 token
     * <p>kvs 里两类 token 都是 JWT，靠 payload 区分：带 {@code dsid}/{@code mid} 的是
     * 媒体用户 token（MUSIC_TOKEN），只有 iss/iat/exp 的是开发者 token（DEV_TOKEN）。</p>
     */
    private static Tokens build(List<String> texts) {
        Set<String> dev = new LinkedHashSet<>();
        Set<String> music = new LinkedHashSet<>();
        for (String text : texts) {
            Matcher matcher = JWT.matcher(text);
            boolean hasJwt = false;
            while (matcher.find()) {
                String jwt = matcher.group();
                if (isMusicUserToken(jwt)) {
                    music.add(jwt);
                } else {
                    dev.add(jwt);
                }
                hasJwt = true;
            }
            if (LONG_TOKEN.matcher(text).matches()) {
                music.add(text);
                continue;
            }
            //一段文本里混着 JWT 和其他字段时，再捞一遍裸的长 base64（跳过 JWT 自己的分段）
            if (hasJwt) {
                collectLongTokens(text, music);
            }
        }
        if (dev.isEmpty() && music.isEmpty()) {
            return new Tokens(List.of(), List.of(), "kvs.sqlitedb 里没解析到 token，可能尚未登录完成");
        }
        return new Tokens(new ArrayList<>(dev), new ArrayList<>(music), null);
    }

    /**
     * 捞出文本里所有的长 base64 串（JWT 的点号分段跳过，避免把 payload/signature 当 token）
     */
    private static void collectLongTokens(String text, Set<String> target) {
        Matcher matcher = LONG_TOKEN.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            boolean partOfJwt = (start > 0 && text.charAt(start - 1) == '.')
                    || (end < text.length() && text.charAt(end) == '.');
            if (!partOfJwt) {
                target.add(matcher.group());
            }
        }
    }

    /**
     * 判断一个 JWT 是不是媒体用户 token：payload 里带 dsid 或 mid
     * <p>开发者 token 的 payload 只有 iss/iat/exp（可能带 origin），
     * 媒体用户 token 一定带账号的 dsid 和媒体用户 id（mid）。</p>
     *
     * @param jwt JWT 字符串
     * @return true 表示 media user token
     */
    public static boolean isMusicUserToken(String jwt) {
        String payload = jwtPayload(jwt);
        return payload.contains("\"mid\"") || payload.contains("\"dsid\"");
    }

    /**
     * 解出 JWT 的 payload（base64url），失败返回空串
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

    private static void deleteQuietly(Path dir) {
        try (var paths = Files.walk(dir)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    //临时目录清不掉不影响结果
                }
            });
        } catch (IOException e) {
            log.debug("apple 临时目录清理失败：{}", e.toString());
        }
    }
}
