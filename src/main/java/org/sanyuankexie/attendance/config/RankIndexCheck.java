package org.sanyuankexie.attendance.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
@DependsOnDatabaseInitialization
class RankIndexCheck {

    private static final Set<String> RANK_KEY = Set.of("user_id", "week", "term");
    private final DataSource dataSource;

    RankIndexCheck(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @PostConstruct
    void check() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            validate(connection);
        }
    }

    static void validate(Connection connection) throws SQLException {
        var metadata = connection.getMetaData();
        Map<String, Set<String>> keys = new HashMap<>();
        try (var rows = metadata.getIndexInfo(connection.getCatalog(), connection.getSchema(),
                "attendance_rank", true, false)) {
            while (rows.next()) {
                String name = rows.getString("INDEX_NAME");
                if (name == null || rows.getBoolean("NON_UNIQUE")) {
                    continue;
                }
                String column = rows.getString("COLUMN_NAME");
                keys.computeIfAbsent(name, ignored -> new HashSet<>())
                        .add(column == null ? "" : column.toLowerCase(Locale.ROOT));
            }
        }
        if (!keys.containsValue(RANK_KEY)) {
            throw new IllegalStateException("缺少 attendance_rank 表或 (user_id, week, term) 唯一索引，请按 README 初始化或升级数据库");
        }
        // ON DUPLICATE KEY UPDATE 可能命中任一唯一索引，包括旧库中不区分学期的索引。
        keys.forEach((name, columns) -> {
            if (!columns.contains("id") && !columns.containsAll(RANK_KEY)) {
                throw new IllegalStateException("attendance_rank 存在可能导致排名串账的唯一索引 " + name + "，请按 README 核对");
            }
        });
    }
}
