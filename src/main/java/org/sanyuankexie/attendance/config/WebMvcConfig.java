package org.sanyuankexie.attendance.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
    private static final String[] ADMIN_PROTECTED_PATHS = {
            "/api/admin/**",
            "/api/appeal/getAppeal",
            "/api/appeal/dealAppeal",
            "/api/user/modify",
            "/api/user/import",
            "/api/user/addSingleUser",
            "/api/user/delete",
            "/api/user/export",
            "/api/record/export",
            "/api/record/export/term"
    };

    private final AuthInterceptor authInterceptor;
    private final String corsAllowedOrigins;

    public WebMvcConfig(
            AuthInterceptor authInterceptor,
            @Value("${attendance.cors-allowed-origins:*}") String corsAllowedOrigins) {
        this.authInterceptor = authInterceptor;
        this.corsAllowedOrigins = corsAllowedOrigins;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns(ADMIN_PROTECTED_PATHS);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] origins = Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        if (origins.length == 0) {
            origins = new String[]{"*"};
        }

        registry.addMapping("/**")
                .allowedOriginPatterns(origins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("Content-Disposition")
                .allowCredentials(false)
                .maxAge(3600);
    }
}
