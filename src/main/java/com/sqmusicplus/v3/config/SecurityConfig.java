package com.sqmusicplus.v3.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private RequireLoginPathScanner pathScanner;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // 自动扫描 @RequireLogin(false) 的路径
        Set<String> annotatedPublicPaths = pathScanner.getPublicPaths();
        
        // 固定的公开路径（登录、版本等）
        List<String> fixedPublicPaths = Arrays.asList(
            "/api/config/login",
            "/api/config/isLogin",
            "/api/version",
            "/mcp"
        );
        
        // 合并所有公开路径
        List<String> allPublicPaths = annotatedPublicPaths.stream()
                .collect(Collectors.toList());
        allPublicPaths.addAll(fixedPublicPaths);
        
        // 添加静态资源路径
        allPublicPaths.addAll(Arrays.asList(
            "/**/*.html",
            "/**/*.js",
            "/**/*.css",
            "/**/*.md",
            "/**/*.png",
            "/**/*.jpg",
            "/**/*.svg",
            "/**/*.json",
            "/**/*.map",
            "/**/*.woff",
            "/**/*.woff2",
            "/**/*.ttf",
            "/**/*.otf",
            "/**/*.ico",
            "/favicon.ico"
        ));
        
        String[] publicPathArray = allPublicPaths.toArray(new String[0]);
        
        log.debug("🔒 Spring Security 配置的公开路径共 {} 个: {}", publicPathArray.length, Arrays.toString(publicPathArray));
        
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // 放行的路径（包括自动扫描的注解路径）
                .requestMatchers(publicPathArray).permitAll()
                // 其他所有请求需要认证
                .anyRequest().authenticated()
            )
            // 未认证/无权限时返回 JSON：默认行为是 403 + 空 body，前端只能看到"资源不存在"之类的假错误
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, e) -> {
                    log.warn("未认证请求被拒绝: {} {}", request.getMethod(), request.getRequestURI());
                    writeJson(response, 401, "未登录或登录已过期，请先调用 /api/config/login 拿 token 并放到 sqmusic 请求头");
                })
                .accessDeniedHandler((request, response, e) -> {
                    log.warn("无权限请求被拒绝: {} {}", request.getMethod(), request.getRequestURI());
                    writeJson(response, 403, "没有访问权限");
                })
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * 直接写 JSON 响应：Spring Security 的默认 401/403 是空 body，
     * 前端拿不到原因，只能显示成"资源不存在"之类的假错误。
     */
    private void writeJson(jakarta.servlet.http.HttpServletResponse response, int status, String msg) throws java.io.IOException {
        response.setStatus(status);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + status + ",\"msg\":\"" + msg + "\",\"data\":null}");
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of("*"));
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setMaxAge(3600L);
        
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
