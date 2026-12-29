package org.sanyuankexie.attendance.service;

import lombok.RequiredArgsConstructor;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.common.security.AdminAuthContext;
import org.sanyuankexie.attendance.common.security.AdminPrincipal;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.util.StringUtils.hasText;

@Service
@RequiredArgsConstructor
public class AdminQueries {
    private final NamedParameterJdbcTemplate db;

    public record Page<T>(long total, List<T> records) {}
    public record Log(long id, long operatorId, String action, String target, long createdAt) {}
    public record Member(long id, String name, String dept, String grade, String location, String email,
                         String githubId, String learn) {}
    public record Filters(String id, String name, String dept, String grade, String location, String githubId,
                          String learn) {}

    public Page<Log> logs(int page, int size) {
        AdminPrincipal actor = AdminAuthContext.requireCurrent();
        String from = " FROM admin_log";
        Map<String, Object> values = new HashMap<>();
        if (actor.role() == AdminPrincipal.MINISTER) {
            from += " WHERE operator_id = :operator";
            values.put("operator", actor.userId());
        }
        return select(Log.class, "id, operator_id, action, target, created_at", from,
                " ORDER BY id DESC", values, page, size);
    }

    public Page<Member> members(Filters f, int page, int size) {
        String scope = AdminAuthContext.requireCurrent().dept();
        if (hasText(f.dept())) AdminAuthContext.checkDepartment(f.dept());
        String from = " FROM `user` WHERE 1=1";
        Map<String, Object> values = new HashMap<>();
        String dept = scope == null ? f.dept() : scope;
        if (hasText(dept)) {
            from += " AND dept = :dept";
            values.put("dept", dept);
        }
        if (hasText(f.grade())) {
            if (!f.grade().matches("[0-9]{1,4}")) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "年级格式不正确");
            }
            from += " AND grade = :grade";
            values.put("grade", Integer.parseInt(f.grade()));
        }
        from += contains(values, "id", f.id()) + contains(values, "name", f.name())
                + contains(values, "location", f.location())
                + contains(values, "github_id", f.githubId()) + contains(values, "learn", f.learn());
        return select(Member.class, "id, name, dept, grade, location, email, github_id, learn",
                from, " ORDER BY id", values, page, size);
    }

    private String contains(Map<String, Object> values, String column, String value) {
        if (!hasText(value)) return "";
        values.put(column, value.trim());
        return " AND LOCATE(:" + column + ", " + column + ") > 0";
    }

    private <T> Page<T> select(Class<T> type, String fields, String from, String order,
                               Map<String, Object> values, int page, int size) {
        int limit = Math.clamp(size, 1, 100);
        values.put("limit", limit);
        values.put("offset", (Math.max(1, page) - 1L) * limit);
        long total = db.queryForObject("SELECT COUNT(*)" + from, values, Long.class);
        List<T> records = db.query("SELECT " + fields + from + order + " LIMIT :limit OFFSET :offset",
                values, new DataClassRowMapper<>(type));
        return new Page<>(total, records);
    }
}
