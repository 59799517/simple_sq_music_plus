package com.sqmusicplus.v3.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.TreeSet;

/**
 * 启动完成后把 apple 相关接口的注册情况打进日志。
 * <p>
 * 排查「/api/plug/apple/login 返回 资源不存在」时，这一行就是判据：
 * 日志里有 = 当前跑的 jar 确实注册了这些接口，问题在请求路径/方法；
 * 日志里没有（会打 warn）= 跑的是旧 jar，跟代码无关。
 * </p>
 */
@Slf4j
@Component
public class AppleEndpointReporter {

    @Autowired(required = false)
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        if (requestMappingHandlerMapping == null) {
            return;
        }
        TreeSet<String> paths = new TreeSet<>();
        try {
            requestMappingHandlerMapping.getHandlerMethods().forEach((info, handler) -> {
                if (info.getPathPatternsCondition() == null) {
                    return;
                }
                if (!handler.getBeanType().getSimpleName().contains("PlugController")) {
                    return;
                }
                info.getPathPatternsCondition().getPatterns().forEach(pattern -> {
                    String path = pattern.getPatternString();
                    if (path.contains("/apple/")) {
                        paths.add(path);
                    }
                });
            });
        } catch (Exception e) {
            log.warn("统计 apple 接口注册情况失败", e);
            return;
        }
        if (paths.isEmpty()) {
            log.warn("apple 接口未注册：当前 jar 里没有 /api/plug/apple/*，请确认部署的是最新 jar");
        } else {
            log.info("apple 接口已注册 {} 个：{}", paths.size(), paths);
        }
    }
}
