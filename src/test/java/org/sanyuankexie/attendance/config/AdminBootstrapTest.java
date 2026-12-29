package org.sanyuankexie.attendance.config;

import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.service.AdminService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;

import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class AdminBootstrapTest {
    private final JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
    private final MockEnvironment env = new MockEnvironment();

    @Test
    void missingOrPartialMigrationFailsAtStartup() {
        assertThatThrownBy(() -> AdminBootstrap.checkSchema(db)).hasMessageContaining("V2");
        createAccounts();
        assertThatThrownBy(() -> AdminBootstrap.checkSchema(db)).hasMessageContaining("V2");
        db.execute("CREATE TABLE admin_log (id BIGINT, operator_id BIGINT)");
        assertThatThrownBy(() -> AdminBootstrap.checkSchema(db)).hasMessageContaining("V2");
    }

    @Test
    void productionRequiresConfiguredKeyAndActiveSuperAdmin() {
        env.setActiveProfiles("prod");
        var config = new AdminBootstrap();
        var service = mock(AdminService.class);
        var weak = config.initializeAdmin(service, db, env, "", "", "short");
        assertThatThrownBy(weak::afterPropertiesSet).hasMessageContaining("JWT_SECRET");
        var startup = config.initializeAdmin(service, db, env, "", "", UUID.randomUUID().toString());
        createAccounts();
        db.execute("CREATE TABLE admin_log (id BIGINT, operator_id BIGINT, action VARCHAR, target VARCHAR, created_at BIGINT)");
        db.update("INSERT INTO admin_account(user_id, role, enabled) VALUES (1,1,FALSE),(2,2,TRUE)");
        assertThatThrownBy(startup::afterPropertiesSet).hasMessageContaining("超级管理员");
        db.update("UPDATE admin_account SET enabled=TRUE WHERE user_id=1");
        assertThatCode(startup::afterPropertiesSet).doesNotThrowAnyException();
    }

    private void createAccounts() {
        db.execute("""
                CREATE TABLE admin_account(user_id BIGINT, role INT, dept VARCHAR,
                                           enabled BOOLEAN, password_hash VARCHAR, session_version VARCHAR)
                """);
    }
}
