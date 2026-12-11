package com.sqmusicplus.v3.task;

import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperToken;
import com.sqmusicplus.v3.plug.apple.entity.wrapper.AppleWrapperTokenInfo;
import com.sqmusicplus.v3.plug.apple.utils.AppleTokenStore;
import com.sqmusicplus.v3.plug.apple.utils.AppleWrapperApiUtils;
import com.sqmusicplus.v3.plug.apple.utils.WrapperLiteApiUtils;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * @Classname AppleTokenRefreshTask
 * @Description apple token 同步任务
 * <p>
 * 临时 token（dev）只有 1 小时，wrapper-lite 自己会续期并写回数据卷的 kvs.sqlitedb，
 * 所以这里不用去调登录接口，只要定期把卷里的最新 token 同步到插件配置即可。
 * </p>
 * @Version 1.0.0
 * @Date 2026/10/28
 * @Created by SQ
 */
@Slf4j
@Component
public class AppleTokenRefreshTask {

    /**
     * 同步间隔：10 分钟（dev token 1 小时有效，留足余量）
     */
    private static final long SYNC_INTERVAL_MILLIS = 600_000L;

    @PostConstruct
    public void init() {
        log.debug("AppleTokenRefreshTask 已注册, fixedRate={}ms (每10分钟)", SYNC_INTERVAL_MILLIS);
    }

    /**
     * 启动后先探活 wrapper-lite，正常才同步 token；不正常啥都不做，只报错
     * <p>临时 token（dev）→ plug.apple.token，长期 token（music）→ plug.apple.mediausertoken</p>
     */
    @Scheduled(initialDelay = 5000, fixedRate = SYNC_INTERVAL_MILLIS)
    public void refreshAppleToken() {
        try {
            //1. wrapper-lite 不可用就什么都不做，直接把错误打出来
            if (!WrapperLiteApiUtils.isReachable()) {
                log.error("apple wrapper-lite 不可用（{}），跳过 token 同步", WrapperLiteApiUtils.resolveApiUrl());
                return;
            }
            //2. 数据卷里还没有 token 说明还没登录过，不用调接口
            AppleTokenStore.Tokens tokens = AppleTokenStore.read();
            if (!tokens.hasAny()) {
                log.warn("apple 数据卷里还没有 token（{}），等登录完成后再同步", tokens.error());
                return;
            }
            AppleWrapperToken token = AppleWrapperApiUtils.getToken();
            if (!token.isOk()) {
                log.error("apple token 同步失败：{}", token.getError());
                return;
            }
            AppleWrapperApiUtils.saveToken(token);
            AppleWrapperTokenInfo temp = token.pickTempToken();
            if (temp != null && temp.getExpired() != null && temp.getExpired()) {
                log.warn("apple 临时 token 已过期（{}），wrapper-lite 可能还没续期", temp.getExpireAt());
            }
        } catch (Throwable t) {
            log.error("apple token 同步任务执行失败", t);
        }
    }
}
