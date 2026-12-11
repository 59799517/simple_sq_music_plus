package com.sqmusicplus.v3.plug.apple.utils;

import com.sqmusicplus.v3.base.entity.SqConfig;
import com.sqmusicplus.v3.base.enums.SetConfigEnum;
import com.sqmusicplus.v3.config.SqConfigCache;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperLoginResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AppleTokenStore 的资源打包检查：容器内登录脚本必须随 jar 一起发布
 * <p>脚本是「只有容器 shell」模式下唯一的执行入口，打成资源后容易漏打包，这里钉一下。</p>
 *
 * @author shang
 */
class AppleTokenStoreTest {

    @Test
    @DisplayName("classpath 里有 wrapper-login.sh，且参数与文件协议没变")
    void loginScriptResource() throws Exception {
        try (InputStream in = AppleTokenStore.class.getResourceAsStream("/apple/wrapper-login.sh")) {
            assertNotNull(in, "jar 里缺少 apple/wrapper-login.sh，容器内登录会没有脚本可执行");
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(script.startsWith("#!/bin/sh"), "脚本必须以 shebang 开头，否则 sh 执行会报错");
            assertTrue(script.contains("login.request"), "脚本要读后端写的 login.request");
            assertTrue(script.contains("--code-from-file"), "2FA 验证码走 2fa.txt，必须有 --code-from-file");
            assertTrue(script.contains("--base-dir"), "必须显式传 --base-dir，否则日志/库路径对不上数据卷");
            assertTrue(script.contains("mpl_db/kvs.sqlitedb"), "库文件在数据卷根的 mpl_db 下，不能写回 android 私有目录");
            assertTrue(script.contains("WRAPPER_LOGIN_TTL"),
                    "过期的 login.request 不能再执行登录，否则容器重启会拿旧请求重新登录、反复推 2FA");
            //容器里是 dash：带 CR 会在 set 那行报 Illegal option -，整段脚本都不执行
            assertFalse(script.contains("\r"), "脚本里不能有 CR（含 CRLF），必须整份都是 LF 行尾");
            assertTrue(script.endsWith("\n"), "脚本末尾要有换行");
        }
    }

    @Test
    @DisplayName("kvs 路径：<数据卷>/mpl_db/kvs.sqlitedb（真机实测结构）")
    void kvsLocation() {
        String path = AppleTokenStore.kvsFile().toString().replace('\\', '/');
        assertTrue(path.endsWith("/mpl_db/kvs.sqlitedb"), "库文件应在数据卷根的 mpl_db 下，实际：" + path);
        assertFalse(path.contains("data/data/com.apple.android.music"),
                "launcher 的 --base-dir 就是数据卷本身，android 私有目录那层在真机上不存在：" + path);
    }

    @Test
    @DisplayName("normalizeLineEnding：CRLF / 孤立 CR 都转成 LF")
    void normalizeLineEnding() {
        assertEquals("#!/bin/sh\nset -u\n", AppleTokenStore.normalizeLineEnding("#!/bin/sh\r\nset -u\r\n"));
        assertEquals("a\nb\n", AppleTokenStore.normalizeLineEnding("a\rb\r"));
        assertEquals("user:pass", AppleTokenStore.normalizeLineEnding("user:pass"));
        assertEquals("", AppleTokenStore.normalizeLineEnding(null));
    }

    @Test
    @DisplayName("JWT 分类：带 dsid/mid 的是 media-user-token，只有 iss/exp 的是开发者 token")
    void jwtClassifyByPayload() {
        String dev = jwt("{\"iss\":\"M62YD85FTQ\",\"iat\":1,\"exp\":2}");
        String mut = jwt("{\"iss\":\"UDK28SN10P\",\"iat\":1,\"exp\":2,\"dsid\":\"885590144\",\"mid\":\"W259\"}");
        assertFalse(AppleTokenStore.isMusicUserToken(dev), "开发者 token 不应被当成 media-user-token");
        assertTrue(AppleTokenStore.isMusicUserToken(mut), "带 dsid/mid 的 JWT 必须是 media-user-token");
        assertFalse(AppleTokenStore.isMusicUserToken("not-a-jwt"));
    }

    @Test
    @DisplayName("MUSIC_TOKEN 即使也是 JWT，也要留在 music 列表里（否则歌词固定 400）")
    void musicTokenFileStaysInMusicList(@TempDir Path dir) throws Exception {
        String dev = jwt("{\"iss\":\"M62YD85FTQ\",\"iat\":1,\"exp\":2}");
        String mut = jwt("{\"iss\":\"UDK28SN10P\",\"iat\":1,\"exp\":2,\"dsid\":\"885590144\",\"mid\":\"W259\"}");
        Files.writeString(dir.resolve("DEV_TOKEN"), dev, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("MUSIC_TOKEN"), mut, StandardCharsets.UTF_8);
        useDataDir(dir);

        AppleTokenStore.Tokens tokens = AppleTokenStore.read();
        assertEquals(List.of(dev), tokens.devTokens(), "DEV_TOKEN 只能进 dev");
        assertEquals(List.of(mut), tokens.musicTokens(), "MUSIC_TOKEN 必须进 music，作为 Media-User-Token");
    }

    @Test
    @DisplayName("启动清理：已登录时删掉残留 login.request / 2fa.txt，running 归位成 idle")
    void cleanupWhenLoggedIn(@TempDir Path dir) throws Exception {
        useDataDir(dir);
        Files.writeString(dir.resolve("DEV_TOKEN"), jwt("{\"iss\":\"M62YD85FTQ\",\"iat\":1,\"exp\":2}"));
        Files.writeString(dir.resolve("MUSIC_TOKEN"),
                jwt("{\"iss\":\"UDK28SN10P\",\"iat\":1,\"exp\":2,\"dsid\":\"885590144\",\"mid\":\"W259\"}"));
        Files.writeString(dir.resolve("login.request"), "user:pass");
        Files.writeString(dir.resolve("2fa.txt"), "123456");
        Files.writeString(dir.resolve("login.state"), "running\n");

        String result = AppleTokenStore.cleanupLoginArtifacts();

        assertFalse(Files.exists(dir.resolve("login.request")),
                "残留登录请求必须删掉，否则 wrapper 容器重启会拿它重新登录、Apple 又推 2FA");
        assertFalse(Files.exists(dir.resolve("2fa.txt")), "已登录时旧验证码要清掉，否则下次登录读到旧码");
        assertEquals("idle", Files.readString(dir.resolve("login.state")).trim());
        assertTrue(result.contains("login.request"), "清理结果要能看出做了什么：" + result);
    }

    @Test
    @DisplayName("启动清理：上次登录被中断（库/token 被挪成 .bak）时还原，不逼用户重新登录")
    void cleanupRestoresInterruptedLogin(@TempDir Path dir) throws Exception {
        useDataDir(dir);
        Files.writeString(dir.resolve("DEV_TOKEN.bak"), jwt("{\"iss\":\"M62YD85FTQ\",\"iat\":1,\"exp\":2}"));
        Files.writeString(dir.resolve("MUSIC_TOKEN.bak"),
                jwt("{\"iss\":\"UDK28SN10P\",\"iat\":1,\"exp\":2,\"dsid\":\"885590144\",\"mid\":\"W259\"}"));
        Files.writeString(dir.resolve("login.request"), "user:pass");
        Files.writeString(dir.resolve("login.state"), "running\n");

        String result = AppleTokenStore.cleanupLoginArtifacts();

        assertTrue(Files.isRegularFile(dir.resolve("MUSIC_TOKEN")), "中断登录前的 token 要还原回来");
        assertFalse(Files.exists(dir.resolve("login.request")));
        assertEquals("idle", Files.readString(dir.resolve("login.state")).trim(),
                "还原出登录态后状态要归位成 idle，不能一直挂着 running");
        assertTrue(result.contains("已还原"), "清理结果要体现还原动作：" + result);
    }

    @Test
    @DisplayName("启动清理：没登录且 running 早就停了，改成 interrupted，不再提示填验证码")
    void cleanupStaleRunningState(@TempDir Path dir) throws Exception {
        useDataDir(dir);
        Path state = dir.resolve("login.state");
        Files.writeString(state, "running\n");
        Files.setLastModifiedTime(state, FileTime.fromMillis(System.currentTimeMillis() - 10 * 60_000L));

        AppleTokenStore.cleanupLoginArtifacts();

        assertEquals("interrupted", Files.readString(state).trim(),
                "卡在 running 的残影会让前端一直弹验证码框，必须改掉");
    }

    @Test
    @DisplayName("已登录时 /login 不再写登录请求（force=false），重启不会反复触发 2FA")
    void loginSkipsWhenLoggedIn(@TempDir Path dir) throws Exception {
        useDataDir(dir);
        Files.writeString(dir.resolve("DEV_TOKEN"), jwt("{\"iss\":\"M62YD85FTQ\",\"iat\":1,\"exp\":2}"));
        Files.writeString(dir.resolve("MUSIC_TOKEN"),
                jwt("{\"iss\":\"UDK28SN10P\",\"iat\":1,\"exp\":2,\"dsid\":\"885590144\",\"mid\":\"W259\"}"));

        AppleWrapperLoginResult result = AppleWrapperApiUtils.login(null, null, false);

        assertTrue(result.isOk(), "已登录时应直接成功返回：" + result.getError());
        assertEquals(Boolean.TRUE, result.getLoggedIn());
        assertFalse(Files.exists(dir.resolve("login.request")),
                "force=false 且已有登录态时不能再写 login.request，否则容器会重新登录");
    }

    @Test
    @DisplayName("登录不传账号密码时，用配置表里保存的凭据写登录请求")
    void loginUsesSavedCredential(@TempDir Path dir) throws Exception {
        useDataDir(dir, "demo@apple.com", "secret-pass");

        AppleWrapperLoginResult result = AppleWrapperApiUtils.login(null, null, false);

        assertTrue(result.isOk(), "有保存的凭据时应该能直接登录：" + result.getError());
        assertEquals(Boolean.TRUE, result.getNeedCode(), "写入登录请求后要提示等验证码");
        assertEquals("demo@apple.com:secret-pass",
                Files.readString(dir.resolve("login.request")).trim(),
                "登录请求要用库里保存的账号密码");
    }

    @Test
    @DisplayName("登录不传参且库里也没凭据时，提示首次登录要在 body 里带上 username/password")
    void loginWithoutCredential(@TempDir Path dir) throws Exception {
        useDataDir(dir);

        AppleWrapperLoginResult result = AppleWrapperApiUtils.login(null, null, false);

        assertFalse(result.isOk(), "没有凭据时不能假装登录成功");
        assertTrue(result.getMessage().contains("username"), "错误提示要告诉调用方怎么传参：" + result.getMessage());
        assertFalse(Files.exists(dir.resolve("login.request")), "没有凭据不应该往卷里写登录请求");
    }

    private static void useDataDir(Path dir) {
        useDataDir(dir, null, null);
    }

    private static void useDataDir(Path dir, String username, String password) {
        HashMap<String, SqConfig> map = new HashMap<>();
        map.put(SetConfigEnum.PLUG_APPLE_WRAPPERDATA.getKey(),
                config(SetConfigEnum.PLUG_APPLE_WRAPPERDATA, dir.toString()));
        if (username != null) {
            map.put(SetConfigEnum.PLUG_APPLE_USERNAME.getKey(),
                    config(SetConfigEnum.PLUG_APPLE_USERNAME, username));
            map.put(SetConfigEnum.PLUG_APPLE_PASSWORD.getKey(),
                    config(SetConfigEnum.PLUG_APPLE_PASSWORD, password));
        }
        SqConfigCache.setSqConfigMap(map);
    }

    private static SqConfig config(SetConfigEnum configEnum, String value) {
        SqConfig config = new SqConfig();
        config.setConfigKey(configEnum.getKey());
        config.setConfigName(configEnum.getDescribe());
        config.setConfigValue(value);
        return config;
    }

    private static String jwt(String payloadJson) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8)) + "."
                + encoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8)) + ".c2ln";
    }
}
