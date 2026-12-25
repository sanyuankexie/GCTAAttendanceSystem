package org.sanyuankexie.attendance.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.sanyuankexie.attendance.common.security.AdminAuthContext;
import org.sanyuankexie.attendance.common.security.AdminPrincipal;
import org.sanyuankexie.attendance.common.security.JwtTokenService;
import org.sanyuankexie.attendance.mapper.UserMapper;
import org.sanyuankexie.attendance.model.User;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

@Component
public class AuthInterceptor implements AsyncHandlerInterceptor {
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String UNAUTHORIZED_BODY = "{\"code\":-401,\"msg\":\"未登录或登录已过期\"}";

    private final JwtTokenService jwtTokenService;
    private final UserMapper userMapper;

    public AuthInterceptor(JwtTokenService jwtTokenService, UserMapper userMapper) {
        this.jwtTokenService = jwtTokenService;
        this.userMapper = userMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        AdminAuthContext.clear();

        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            String token = authHeader.substring(BEARER_PREFIX.length()).trim();
            Optional<AdminPrincipal> principalOpt = jwtTokenService.parseToken(token);
            if (principalOpt.isPresent()) {
                AdminPrincipal principal = principalOpt.get();
                if (principal.role() > 0) {
                    User user = userMapper.selectByUserId(principal.userId());
                    if (user != null && user.getRole() != null && user.getRole() > 0) {
                        AdminAuthContext.set(new AdminPrincipal(user.getId(), user.getRole()));
                        return true;
                    }
                }
            }
        }

        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(UNAUTHORIZED_BODY);
        return false;
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        AdminAuthContext.clear();
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        AdminAuthContext.clear();
    }
}
