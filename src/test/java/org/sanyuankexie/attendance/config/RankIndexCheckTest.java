package org.sanyuankexie.attendance.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertThrows;

class RankIndexCheckTest {

    private Connection connection;

    @BeforeEach
    void open() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:;MODE=MySQL;DATABASE_TO_LOWER=TRUE");
    }

    @AfterEach
    void close() throws SQLException {
        connection.close();
    }

    @Test
    void rejectsMissingTableAndNonUniqueOrExtendedIndex() throws SQLException {
        assertThrows(IllegalStateException.class, () -> RankIndexCheck.validate(connection));
        execute("CREATE TABLE attendance_rank(id INT PRIMARY KEY, user_id BIGINT, week INT, term VARCHAR(32))");
        execute("CREATE INDEX ordinary ON attendance_rank(user_id, week, term)");
        execute("CREATE UNIQUE INDEX extended_key ON attendance_rank(user_id, week, term, id)");
        assertThrows(IllegalStateException.class, () -> RankIndexCheck.validate(connection));
    }

    @Test
    void acceptsEquivalentKeyButRejectsConflictingLegacyKey() throws SQLException {
        execute("CREATE TABLE attendance_rank(id INT PRIMARY KEY, user_id BIGINT, week INT, term VARCHAR(32))");
        execute("CREATE UNIQUE INDEX custom_name ON attendance_rank(term, user_id, week)");
        RankIndexCheck.validate(connection);
        execute("CREATE UNIQUE INDEX legacy ON attendance_rank(user_id, week)");
        assertThrows(IllegalStateException.class, () -> RankIndexCheck.validate(connection));
    }

    private void execute(String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
