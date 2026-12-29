package com.whut.training.config;

import com.whut.training.interceptor.RequestLoggingInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** MVC owns the origin allowlist and request logging; authentication runs in the security chain. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final RequestLoggingInterceptor requestLoggingInterceptor;
    private final String[] allowedOrigins;

    public WebConfig(RequestLoggingInterceptor requestLoggingInterceptor,
                     @Value("${app.cors.allowed-origins:http://localhost:5173}") String allowedOrigins) {
        this.requestLoggingInterceptor = requestLoggingInterceptor;
        this.allowedOrigins = java.util.Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isBlank())
                .toArray(String[]::new);
    }

        /**
         * 配置跨域规则。
         *
         * @param registry CORS 注册器。
         */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type", "X-Refresh-Token")
                .exposedHeaders("Content-Disposition")
                .allowCredentials(false);
    }

        /**
         * 注册拦截器。
         *
         * @param registry 拦截器注册器。
         */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(requestLoggingInterceptor)
                .addPathPatterns("/api/**");
    }
}
