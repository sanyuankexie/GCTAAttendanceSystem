package org.sanyuankexie.attendance;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.sanyuankexie.attendance.common.helper.TimeHelper;
import org.sanyuankexie.attendance.common.security.AdminAuthContext;
import org.sanyuankexie.attendance.common.security.AdminPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.sanyuankexie.attendance.common.security.JwtTokenService;
import org.sanyuankexie.attendance.model.User;
import org.sanyuankexie.attendance.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    protected static final String TEST_TERM = "2023_2024_2";
    protected static final String TEST_ADMIN_PASSWORD = "test-admin-password";
    private static final String HASH = new BCryptPasswordEncoder(4).encode(TEST_ADMIN_PASSWORD);
    protected static final int TEST_CURRENT_WEEK = 5;
    protected static final long ADMIN_USER_ID = 2022000001L;
    protected static final long STUDENT_USER_ID = 2023000001L;

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected JwtTokenService jwtTokenService;

    @Autowired
    protected UserService userService;

    @MockitoBean
    protected JavaMailSender javaMailSender;

    @MockitoSpyBean
    protected TimeHelper timeHelper;

    @BeforeEach
    void resetTestState() {
        AdminAuthContext.clear();
        jdbcTemplate.execute("DELETE FROM admin_log");
        jdbcTemplate.execute("DELETE FROM admin_account");
        jdbcTemplate.execute("DELETE FROM appeal_record");
        jdbcTemplate.execute("DELETE FROM attendance_record");
        jdbcTemplate.execute("DELETE FROM attendance_rank");
        jdbcTemplate.execute("DELETE FROM `user`");

        Object defenderMap = ReflectionTestUtils.getField(userService, "defenderMap");
        if (defenderMap instanceof Map<?, ?> map) {
            map.clear();
        }

        Mockito.reset(javaMailSender, timeHelper);
        when(javaMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
        doReturn(false).when(timeHelper).noAllSign(anyLong());
        doReturn(false).when(timeHelper).noStart(anyLong());
        doReturn(TEST_CURRENT_WEEK).when(timeHelper).getNowWeek();
    }

    @AfterEach
    void cleanupAuthContext() {
        AdminAuthContext.clear();
    }

    protected void insertUser(
            long id,
            String name,
            String dept,
            String location,
            String email,
            String githubId,
            Integer grade,
            String learn,
            int role
    ) {
        jdbcTemplate.update(
                "INSERT INTO `user` (id, name, dept, location, email, github_id, grade, learn, role) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, name, dept, location, email, githubId, grade, learn, role
        );
    }

    protected User insertDefaultAdmin() {
        insertUser(
                ADMIN_USER_ID,
                "AdminUser",
                "软件部",
                "5111",
                "admin@kexie.space",
                "admin-gh",
                22,
                "后端开发",
                2
        );
        insertAccount(ADMIN_USER_ID, 2, null);
        return userService.getUserByUserId(ADMIN_USER_ID);
    }

    protected User insertDefaultStudent() {
        insertUser(
                STUDENT_USER_ID,
                "StudentOne",
                "软件部",
                "5111",
                "student1@kexie.space",
                "stu1-gh",
                23,
                "后端开发",
                0
        );
        return userService.getUserByUserId(STUDENT_USER_ID);
    }

    protected void insertAccount(long id, int role, String dept) {
        jdbcTemplate.update("""
                INSERT INTO admin_account(user_id, role, dept, password_hash, session_version)
                VALUES (?, ?, ?, ?, 'test-session')
                """, id, role, dept, HASH);
    }

    protected String ministerBearer(long id, String dept) {
        insertAccount(id, 3, dept);
        return "Bearer " + jwtTokenService.generateToken(new AdminPrincipal(id, 3, dept, "test-session"));
    }

    protected void asAdmin() {
        AdminAuthContext.set(new AdminPrincipal(ADMIN_USER_ID, 2, null, "test-session"));
    }

    protected String adminBearerHeader() {
        return "Bearer " + jwtTokenService.generateToken(new AdminPrincipal(ADMIN_USER_ID, 2, null, "test-session"));
    }

    protected String studentBearerHeader() {
        return "Bearer " + jwtTokenService.generateToken(new AdminPrincipal(STUDENT_USER_ID, 0, null, "test-session"));
    }
}
