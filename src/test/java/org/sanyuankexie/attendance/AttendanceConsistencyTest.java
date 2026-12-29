package org.sanyuankexie.attendance;

import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.common.DTO.UserStatusEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.service.AttendanceRankService;
import org.sanyuankexie.attendance.service.AttendanceRecordService;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttendanceConsistencyTest extends AbstractIntegrationTest {

    @Autowired AttendanceRecordService records;
    @Autowired AttendanceRankService ranks;

    @Test
    void previousTermOnlineRowCannotBlockSignInOrCreditThisTerm() {
        insertDefaultStudent();
        jdbcTemplate.update("""
                INSERT INTO attendance_record (id, user_id, `start`, status, operator_id, term)
                VALUES ('old', ?, 1, 1, ?, '2022_2023_2')
                """, STUDENT_USER_ID, STUDENT_USER_ID);

        assertThat(ranks.getOnlineUserList()).isEmpty();
        assertThat(records.getUserStatus(STUDENT_USER_ID).getStatus()).isEqualTo(UserStatusEnum.OFFLINE);
        assertThat(records.isOnlineByUserId(STUDENT_USER_ID).getStatus()).isZero();
        assertThatThrownBy(() -> userService.signOut(STUDENT_USER_ID)).isInstanceOf(ServiceException.class);
        assertThat(userService.helpSignOut(STUDENT_USER_ID)).isFalse();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_rank", Integer.class)).isZero();

        userService.signIn(STUDENT_USER_ID);
        assertThat(ranks.getOnlineUserList()).hasSize(1);
        userService.signOut(STUDENT_USER_ID);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM attendance_record WHERE id='old'", Integer.class))
                .isEqualTo(1);
        asAdmin();
        userService.deleteUser(String.valueOf(STUDENT_USER_ID));
        assertThat(userService.getUserByUserId(STUDENT_USER_ID)).isNull();
    }

    @Test
    void ledgerReflectsActualChangesIncludingReductionsAndClamping() {
        insertDefaultStudent();
        insertDefaultAdmin();
        asAdmin();
        adjust("set", "10");
        adjust("set", "8");
        adjust("set", "8");
        adjust("sub", "15");
        adjust("sub", "1");

        assertThat(jdbcTemplate.queryForList("""
                SELECT accumulated_time FROM attendance_record WHERE status = 3 ORDER BY accumulated_time
                """, Long.class)).containsExactly(7_200_000L, 28_800_000L);
        assertThat(jdbcTemplate.queryForList("""
                SELECT accumulated_time FROM attendance_record WHERE status = 2
                """, Long.class)).containsExactly(36_000_000L);
        assertThat(jdbcTemplate.queryForObject("SELECT total_time FROM attendance_rank", Long.class)).isZero();
    }

    private void adjust(String operation, String hours) {
        userService.modifyTimeInternal(operation, STUDENT_USER_ID, hours, TEST_CURRENT_WEEK, ADMIN_USER_ID);
    }
}
