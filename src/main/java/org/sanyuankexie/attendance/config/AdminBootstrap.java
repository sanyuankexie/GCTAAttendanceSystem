package org.sanyuankexie.attendance.config;

import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.service.AdminService;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;

@Configuration
@Slf4j
public class AdminBootstrap {
    @Bean
    @DependsOnDatabaseInitialization
    InitializingBean initializeAdmin(AdminService admins, JdbcTemplate db, Environment environment,
            @Value("${attendance.bootstrap-id:}") String id,
            @Value("${attendance.bootstrap-password:}") String password,
            @Value("${attendance.jwt-secret:}") String secret) {
        return () -> {
            boolean production = environment.matchesProfiles("prod");
            if (production && secret.strip().getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("生产环境请配置至少 32 字节的 ATTENDANCE_JWT_SECRET");
            }
            checkSchema(db);
            if (!id.isBlank() || !password.isEmpty()) {
                if (!id.matches("[1-9][0-9]{9}") || password.isBlank()) {
                    throw new IllegalArgumentException("请同时配置首次超管的 10 位学号和密码");
                }
                admins.bootstrap(Long.parseLong(id), password);
            }
            if (db.queryForList("SELECT user_id FROM admin_account WHERE role=1 AND enabled=TRUE AND dept IS NULL LIMIT 1").isEmpty()) {
                String message = "缺少启用的超级管理员，请按 README 检查首次初始化配置或恢复已有超管";
                if (production) throw new IllegalStateException(message);
                log.warn(message);
            }
        };
    }

    static void checkSchema(JdbcTemplate db) {
        try {
            db.queryForList("SELECT user_id, password_hash, role, dept, enabled, session_version FROM admin_account WHERE 1=0");
            db.queryForList("SELECT id, operator_id, action, target, created_at FROM admin_log WHERE 1=0");
        } catch (DataAccessException ex) {
            throw new IllegalStateException("管理员表检查失败，请按 README 核对 V2 迁移及数据库权限", ex);
        }
    }
}
