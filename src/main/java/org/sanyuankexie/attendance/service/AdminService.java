package org.sanyuankexie.attendance.service;

import lombok.RequiredArgsConstructor;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.common.security.AdminAuthContext;
import org.sanyuankexie.attendance.common.security.AdminPrincipal;
import org.sanyuankexie.attendance.common.security.JwtTokenService;
import org.sanyuankexie.attendance.mapper.UserMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.sanyuankexie.attendance.common.exception.CExceptionEnum.*;
import static org.sanyuankexie.attendance.common.security.AdminPrincipal.*;

@Service
@RequiredArgsConstructor
public class AdminService {
    private static final Set<String> DEPARTMENTS = Set.of("软件部", "硬件部", "多媒体部", "安全部");
    private final JdbcTemplate db;
    private final JwtTokenService tokens;
    private final UserMapper users;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    public record Account(long id, String name, int role, String dept, boolean enabled) {}
    private record Credentials(AdminPrincipal principal, String hash) {}

    private static final String ACCOUNTS = """
            SELECT a.user_id, COALESCE(u.name, '初始管理员') AS name, a.role, a.dept, a.enabled
            FROM admin_account a LEFT JOIN `user` u ON u.id = a.user_id
            """;
    private static final RowMapper<Account> ACCOUNT_ROW = (rs, i) -> new Account(
            rs.getLong("user_id"), rs.getString("name"), rs.getInt("role"),
            rs.getString("dept"), rs.getBoolean("enabled"));

    private Credentials credentials(long id) {
        return db.query("""
                SELECT role, dept, session_version, password_hash FROM admin_account
                WHERE user_id = ? AND enabled = TRUE
                """, (rs, i) -> new Credentials(new AdminPrincipal(id, rs.getInt("role"),
                rs.getString("dept"), rs.getString("session_version")), rs.getString("password_hash")), id)
                .stream().findFirst().orElse(null);
    }

    public boolean isCurrent(AdminPrincipal principal) {
        Credentials current = credentials(principal.userId());
        return current != null && current.principal().equals(principal)
                && switch (principal.role()) {
                    case SUPER, PRESIDIUM -> principal.dept() == null;
                    case MINISTER -> principal.dept() != null && DEPARTMENTS.contains(principal.dept());
                    default -> false;
                };
    }

    private final String dummyHash = passwords.encode("timing-placeholder");

    private boolean matches(String password, Credentials account) {
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return false;
        }
        if (account == null) {
            passwords.matches(password, dummyHash);
            return false;
        }
        return passwords.matches(password, account.hash());
    }

    public String login(long id, String password) {
        Credentials account = credentials(id);
        if (!matches(password, account)) {
            throw new ServiceException(LOGIN_FAILED);
        }
        log(id, "登录", String.valueOf(id));
        return tokens.generateToken(account.principal());
    }

    public Account me() {
        return db.queryForObject(ACCOUNTS + " WHERE a.user_id = ?", ACCOUNT_ROW, AdminAuthContext.requireCurrentUserId());
    }

    private void requireSuper() {
        if (AdminAuthContext.requireCurrent().role() != SUPER) {
            throw new ServiceException(FORBIDDEN);
        }
    }

    public List<Account> accounts() {
        requireSuper();
        return db.query(ACCOUNTS + " ORDER BY a.role, a.user_id", ACCOUNT_ROW);
    }

    private String hash(String password) {
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 10
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ServiceException(INVALID_PARAM, "密码至少 10 个字符，最多 72 个 UTF-8 字节");
        }
        return passwords.encode(password);
    }

    private String department(int role, String dept) {
        if (role == SUPER || role == PRESIDIUM) return null;
        if (role == MINISTER && dept != null && DEPARTMENTS.contains(dept)) return dept;
        throw new ServiceException(INVALID_PARAM, "角色或管理部门无效");
    }

    @Transactional
    public void bootstrap(long id, String password) {
        if (!lockAccounts().isEmpty()) return;
        if (id < 1_000_000_000L || id > 9_999_999_999L) {
            throw new IllegalArgumentException("首次超管学号必须是 10 位正整数");
        }
        insert(id, SUPER, null, password);
        log(id, "初始化超级管理员", String.valueOf(id));
    }

    private void insert(long id, int role, String dept, String password) {
        db.update("""
                INSERT INTO admin_account (user_id, role, dept, password_hash, session_version)
                VALUES (?, ?, ?, ?, ?)
                """, id, role, dept, hash(password), UUID.randomUUID().toString());
    }

    private List<Long> lockAccounts() {
        return db.queryForList("SELECT user_id FROM admin_account ORDER BY user_id FOR UPDATE", Long.class);
    }

    // Serialize changes and recheck the caller after locking. Two super admins cannot revoke each other.
    private List<Long> authorizeChange(long id) {
        requireSuper();
        if (id == AdminAuthContext.requireCurrentUserId()) {
            throw new ServiceException(FORBIDDEN, "请由其他超级管理员管理你的账号");
        }
        List<Long> ids = lockAccounts();
        if (!isCurrent(AdminAuthContext.requireCurrent())) throw new ServiceException(UNAUTHORIZED);
        return ids;
    }

    private void requireTarget(long id) {
        if (!authorizeChange(id).contains(id)) throw new ServiceException(INVALID_PARAM, "账号不存在");
    }

    @Transactional
    public void create(long id, int role, String dept, String password) {
        requireSuper();
        if (users.lockByUserId(id) == null) throw new ServiceException(USER_ID_NO_EXIST);
        if (authorizeChange(id).contains(id)) throw new ServiceException(INVALID_PARAM, "管理员账号已存在");
        String scope = department(role, dept);
        insert(id, role, scope, password);
        audit("创建管理员", describe(id, role, scope));
    }

    private String describe(long id, int role, String dept) {
        return id + " · " + switch (role) {
            case SUPER -> "超级管理员";
            case PRESIDIUM -> "主席团";
            default -> dept + "部长";
        };
    }

    @Transactional
    public void update(long id, int role, String dept, boolean enabled) {
        requireTarget(id);
        String scope = department(role, dept);
        db.update("UPDATE admin_account SET role=?, dept=?, enabled=?, session_version=? WHERE user_id=?",
                role, scope, enabled, UUID.randomUUID().toString(), id);
        audit(enabled ? "更新管理员（启用）" : "禁用管理员", describe(id, role, scope));
    }

    @Transactional
    public void delete(long id) {
        requireTarget(id);
        db.update("DELETE FROM admin_account WHERE user_id=?", id);
        audit("删除管理员", String.valueOf(id));
    }

    @Transactional
    public void resetPassword(long id, String password) {
        requireTarget(id);
        db.update("UPDATE admin_account SET password_hash=?, session_version=? WHERE user_id=?",
                hash(password), UUID.randomUUID().toString(), id);
        audit("重置密码", String.valueOf(id));
    }

    @Transactional
    public void changePassword(String oldPassword, String password) {
        AdminPrincipal actor = AdminAuthContext.requireCurrent();
        if (!matches(oldPassword, credentials(actor.userId()))) throw new ServiceException(PASSWORD_INCORRECT);
        if (password != null && password.equals(oldPassword)) throw new ServiceException(INVALID_PARAM, "请使用新密码");
        int changed = db.update("""
                UPDATE admin_account SET password_hash=?, session_version=?
                WHERE user_id=? AND session_version=? AND enabled=TRUE
                """, hash(password), UUID.randomUUID().toString(), actor.userId(), actor.version());
        if (changed != 1) throw new ServiceException(UNAUTHORIZED);
        audit("修改个人密码", String.valueOf(actor.userId()));
    }

    public void audit(String action, String target) {
        log(AdminAuthContext.requireCurrentUserId(), action, target);
    }

    private void log(long operator, String action, String target) {
        db.update("INSERT INTO admin_log (operator_id, action, target, created_at) VALUES (?, ?, ?, ?)",
                operator, action, target.length() > 255 ? target.substring(0, 254) + "…" : target, System.currentTimeMillis());
    }
}
