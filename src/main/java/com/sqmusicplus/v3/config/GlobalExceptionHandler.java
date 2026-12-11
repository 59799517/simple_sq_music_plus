package com.sqmusicplus.v3.config;

import com.sqmusicplus.v3.config.exception.IgnoreDownloadException;
import com.sqmusicplus.v3.config.exception.SQException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.server.PathContainer;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * @Classname GlobalExceptionHandler
 * @Description 全局异常处理
 * @Version 1.0.0
 * @Date 2025/7/24 17:42
 * @Created by SQ
 */
@Slf4j
@ControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 用来判断"路径存在但请求方法不对"。懒加载避免和 SecurityConfig 形成启动期循环依赖
     */
    @Lazy
    @Autowired(required = false)
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    @ExceptionHandler(value = Exception.class)
    @ResponseBody
    public AjaxResult exceptionHandler(Exception e) {
        // 日志记录异常信息
        log.error("全局异常捕获：", e);
        // 返回统一的错误响应格式
        return AjaxResult.error(e.getMessage());
    }

    /**
     * 处理静态资源不存在的异常。
     * <p>Spring MVC 在"没有 controller 匹配"时会落到静态资源处理器，抛这个异常，
     * 所以它其实包含两种完全不同的情况：路径写错了，或者路径对但请求方法不对（GET 打 POST 接口）。
     * 以前统一返回"资源不存在"，排查时会被带偏，这里把真实原因写清楚。</p>
     */
    @ExceptionHandler(value = NoResourceFoundException.class)
    @ResponseBody
    public AjaxResult noResourceFoundHandler(NoResourceFoundException e, HttpServletRequest request) {
        String rawPath = e.getResourcePath();
        // .well-known 是 Chrome DevTools 的调试请求，favicon.ico 是浏览器图标
        if (rawPath != null && (rawPath.contains(".well-known") || rawPath.contains("favicon.ico"))) {
            log.debug("静态资源不存在(可忽略): {}", rawPath);
            return AjaxResult.error(404, "资源不存在");
        }

        String path = "/" + (rawPath == null ? "" : rawPath.replaceFirst("^/", ""));
        Set<String> allowedMethods = allowedMethodsFor(path);
        if (!allowedMethods.isEmpty()) {
            log.warn("接口路径存在但请求方法不对: {} {}，该接口只支持 {}", request.getMethod(), path, allowedMethods);
            String allow = String.join("/", allowedMethods);
            return AjaxResult.error(405, "接口 " + path + " 只支持 " + allow + " 请求，当前用的是 "
                    + request.getMethod() + "，请改成 " + allow + " 再调用");
        }

        // Spring Boot 3 起不再自动忽略结尾斜杠：/api/xxx/ 与 /api/xxx 是两个路径
        if (path.length() > 1 && path.endsWith("/")) {
            String trimmed = path.substring(0, path.length() - 1);
            if (!allowedMethodsFor(trimmed).isEmpty()) {
                log.warn("接口路径多了结尾斜杠: {}", path);
                return AjaxResult.error(404, "接口路径多了结尾斜杠：" + path + " 应该写成 " + trimmed
                        + "（Spring Boot 3 不再自动忽略结尾斜杠）");
            }
        }

        log.warn("接口不存在: {} {}", request.getMethod(), path);
        return AjaxResult.error(404, "接口不存在：" + request.getMethod() + " " + path
                + "（后端没有这个映射：检查路径拼写，或后端 jar 不是当前版本）");
    }

    /**
     * 请求方法不支持（Spring 能直接识别的情况）
     */
    @ExceptionHandler(value = HttpRequestMethodNotSupportedException.class)
    @ResponseBody
    public AjaxResult methodNotSupportedHandler(HttpRequestMethodNotSupportedException e, HttpServletRequest request) {
        log.warn("请求方法不支持: {} {}，支持 {}", request.getMethod(), request.getRequestURI(), e.getSupportedHttpMethods());
        return AjaxResult.error(405, "接口 " + request.getRequestURI() + " 不支持 " + request.getMethod()
                + " 请求，支持 " + e.getSupportedHttpMethods());
    }

    /**
     * 缺参数：以前会落到 Exception 分支，前端只看到异常 message（甚至为空）
     */
    @ExceptionHandler(value = MissingServletRequestParameterException.class)
    @ResponseBody
    public AjaxResult missingParameterHandler(MissingServletRequestParameterException e, HttpServletRequest request) {
        log.warn("缺少请求参数: {} {}，缺少 {}", request.getMethod(), request.getRequestURI(), e.getParameterName());
        return AjaxResult.error(400, "缺少参数 " + e.getParameterName() + "（接口 " + request.getRequestURI() + "）");
    }


    @ResponseBody
    public AjaxResult bsqExceptionHandler(SQException e) {
        log.error("业务异常：", e);
        return AjaxResult.error(e.getMsg());
    }

    @ResponseBody
    public AjaxResult bIgnoreDownloadExceptionHandler(IgnoreDownloadException e) {
        log.error("下载异常：", e);
        return AjaxResult.error(e.getMessage());
    }

    /**
     * 找出某个路径上已注册的 controller 支持哪些 HTTP 方法（空集合表示这个路径根本没人注册）
     */
    private Set<String> allowedMethodsFor(String path) {
        if (requestMappingHandlerMapping == null || path.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> methods = new LinkedHashSet<>();
        try {
            PathContainer container = PathContainer.parsePath(path);
            requestMappingHandlerMapping.getHandlerMethods().forEach((info, handler) -> {
                if (info.getPathPatternsCondition() == null) {
                    return;
                }
                boolean matched = info.getPathPatternsCondition().getPatterns().stream()
                        .anyMatch(pattern -> pattern.matches(container));
                if (matched) {
                    info.getMethodsCondition().getMethods().forEach(m -> methods.add(m.name()));
                }
            });
        } catch (Exception ex) {
            log.debug("匹配接口方法失败: {}", path, ex);
        }
        return methods;
    }
}
