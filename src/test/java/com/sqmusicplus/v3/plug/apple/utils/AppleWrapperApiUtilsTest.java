package com.sqmusicplus.v3.plug.apple.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录流程里的日志判定单测：靠容器日志区分「在等 2FA」「密码错了」
 * <p>这两条判定直接决定登录接口返回 needCode 还是报错，写死预期避免以后调文案时踩坑。</p>
 *
 * @author shang
 */
class AppleWrapperApiUtilsTest {

    @Test
    @DisplayName("等验证码：常见几种 wrapper 提示都能识别")
    void needsTwoFactor() {
        assertTrue(AppleWrapperApiUtils.logNeedsTwoFactor("Enter 2FA code: "));
        assertTrue(AppleWrapperApiUtils.logNeedsTwoFactor("Two-factor authentication required"));
        assertTrue(AppleWrapperApiUtils.logNeedsTwoFactor("waiting for code from file /data/2fa.txt"));
        assertTrue(AppleWrapperApiUtils.logNeedsTwoFactor("Please enter the verification code sent to your device"));
        assertTrue(AppleWrapperApiUtils.logNeedsTwoFactor("请输入验证码"));
    }

    @Test
    @DisplayName("等验证码：普通启动日志不能误判")
    void notNeedsTwoFactor() {
        assertFalse(AppleWrapperApiUtils.logNeedsTwoFactor("Login required, starting login flow"));
        assertFalse(AppleWrapperApiUtils.logNeedsTwoFactor("Listening on 0.0.0.0:12340"));
        assertFalse(AppleWrapperApiUtils.logNeedsTwoFactor(""));
        assertFalse(AppleWrapperApiUtils.logNeedsTwoFactor(null));
    }

    @Test
    @DisplayName("登录失败：密码错误、认证失败都能识别")
    void loginFailed() {
        assertTrue(AppleWrapperApiUtils.logLoginFailed("login failed: invalid password"));
        assertTrue(AppleWrapperApiUtils.logLoginFailed("Authentication failed for user"));
        assertTrue(AppleWrapperApiUtils.logLoginFailed("Incorrect password"));
        assertTrue(AppleWrapperApiUtils.logLoginFailed("密码错误"));
    }

    @Test
    @DisplayName("登录失败：等服务启动的正常日志不能误判")
    void notLoginFailed() {
        assertFalse(AppleWrapperApiUtils.logLoginFailed("token refresh interval 1800s"));
        assertFalse(AppleWrapperApiUtils.logLoginFailed("regions: [143441-1,32]"));
        assertFalse(AppleWrapperApiUtils.logLoginFailed(null));
    }
}
