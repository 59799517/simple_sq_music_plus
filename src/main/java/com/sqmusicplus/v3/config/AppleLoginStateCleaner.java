package com.sqmusicplus.v3.config;

import com.sqmusicplus.v3.plug.apple.utils.AppleTokenStore;
import com.sqmusicplus.v3.plug.apple.utils.AppleWrapperApiUtils;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * @Classname AppleLoginStateCleaner
 * @Description apple 登录残留清理：让部署重启不再自己触发 wrapper 登录、也不再弹 2FA 验证码
 * <p>
 * 触发链是这样的：wrapper-lite 容器入口监听数据卷，看到 {@code login.request} 就执行
 * {@code --login 账号:密码 --code-from-file}。所以只要这个文件还在卷里（上次登录没被接走、
 * 或登录成功后进程被别的动作打断没删掉），容器一重启就会重新登录一次；Apple 收到的是一次全新登录，
 * 于是推送 2FA 验证码，前端状态接口也会提示「等待填写验证码」。
 * </p>
 * <p>
 * 这里做两件事：
 * <ol>
 *     <li>启动完成后清掉残留（{@code login.request} / 过期 {@code 2fa.txt} / 卡在 running 的
 *         {@code login.state}），并把被中断登录挪走的 {@code .bak} 登录态还原回来；</li>
 *     <li>服务正常停止时把还没被接走的登录请求删掉，避免它活到下一次启动。</li>
 * </ol>
 * 真正的登录只由用户在界面上提交（{@code /api/plug/apple/login}）触发，重启不参与。
 * </p>
 */
@Slf4j
@Component
public class AppleLoginStateCleaner {

    /**
     * 启动完成后清理，早于 token 同步任务（initialDelay 5s）
     */
    @EventListener(ApplicationReadyEvent.class)
    public void cleanOnStartup() {
        try {
            String result = AppleTokenStore.cleanupLoginArtifacts();
            if ("无残留".equals(result)) {
                log.debug("apple 启动检查：数据卷没有登录残留");
            } else {
                log.info("apple 启动检查：{}", result);
            }
        } catch (Throwable t) {
            log.warn("apple 启动清理登录残留异常：{}", t.toString());
        }
        //账号密码、下载目录、保留方式都走配置表：先把行建好，设置页能填，登录接口也能直接取
        try {
            AppleWrapperApiUtils.ensureAppleConfigs();
        } catch (Throwable t) {
            log.warn("apple 初始化配置失败：{}", t.toString());
        }
    }

    /**
     * 停机时删掉还没被容器接走的登录请求
     * <p>登录脚本一般 3 秒内就会消费掉这个文件，能在这里看到它基本就是「提交后马上重启」，
     * 此时把请求撤掉，比让它活到下次启动、由容器重新登录要安全。</p>
     */
    @PreDestroy
    public void cleanOnShutdown() {
        try {
            if (AppleTokenStore.hasLoginRequest()) {
                AppleTokenStore.clearLoginRequest();
                log.info("apple 停机：已撤销未被容器接走的登录请求，下次启动不会自动登录");
            }
        } catch (Throwable t) {
            log.debug("apple 停机清理登录请求失败：{}", t.toString());
        }
    }
}
