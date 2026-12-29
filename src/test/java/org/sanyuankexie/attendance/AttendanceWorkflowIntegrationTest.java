package org.sanyuankexie.attendance;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.common.DTO.UserStatusEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AttendanceWorkflowIntegrationTest extends AbstractIntegrationTest {

    @Test
    void signInHoldsDatabaseUserLockUntilCommit(
            @org.springframework.beans.factory.annotation.Autowired TransactionTemplate transaction) throws Exception {
        insertDefaultStudent();
        try (var pool = Executors.newSingleThreadExecutor()) {
            Future<Integer> update = transaction.execute(status -> {
                userService.signIn(STUDENT_USER_ID);
                CountDownLatch started = new CountDownLatch(1);
                Future<Integer> competing = pool.submit(() -> {
                    started.countDown();
                    return jdbcTemplate.update("UPDATE `user` SET name = 'changed' WHERE id = ?", STUDENT_USER_ID);
                });
                try {
                    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                }
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> competing.get(300, TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
                return competing;
            });
            assertThat(update.get(5, TimeUnit.SECONDS)).isOne();
        }
    }

    @Test
    void unknownReporterCannotForceSignOut() throws Exception {
        insertDefaultStudent();
        userService.signIn(STUDENT_USER_ID);
        mockMvc.perform(post("/api/user/complaint")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":2023000001,\"operatorUserId\":2099999999}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-203));
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM attendance_record", Integer.class)).isOne();
    }

    @Test
    void fullSignInOnlineSignOutAndRecordQueryFlowMatchesFrontendContract() throws Exception {
        insertDefaultStudent();

        // Sign in
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(STUDENT_USER_ID))
                .andExpect(jsonPath("$.data.userName").value("StudentOne"))
                .andExpect(jsonPath("$.data.totalTime").value("0.00"))
                .andExpect(jsonPath("$.data.week").value(TEST_CURRENT_WEEK));

        // Online list
        mockMvc.perform(get("/api/record/online"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].userId").value(STUDENT_USER_ID))
                .andExpect(jsonPath("$.data[0].userName").value("StudentOne"))
                .andExpect(jsonPath("$.data[0].userDept").value("软件部"))
                .andExpect(jsonPath("$.data[0].userLocation").value("5111"));

        // Online status by userId
        mockMvc.perform(get("/api/record/online/{userId}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(STUDENT_USER_ID))
                .andExpect(jsonPath("$.data.status").value(1))
                .andExpect(jsonPath("$.data.week").value(TEST_CURRENT_WEEK));

        // Current online time record
        mockMvc.perform(get("/api/record/time/{userId}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(STUDENT_USER_ID))
                .andExpect(jsonPath("$.data.status").value("在线"))
                .andExpect(jsonPath("$.data.start").isNumber());

        // Sign out
        mockMvc.perform(post("/api/user/signOut")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(STUDENT_USER_ID))
                .andExpect(jsonPath("$.data.totalTime").value(matchesPattern("^\\d+\\.\\d{2}$")))
                .andExpect(jsonPath("$.data.accumulatedTime").value(matchesPattern("^\\d+\\.\\d{2}$")));

        // Personal records for default term
        mockMvc.perform(get("/api/record/{userId}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("已签退"))
                .andExpect(jsonPath("$.data[0].start").value(matchesPattern("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}$")))
                .andExpect(jsonPath("$.data[0].end").value(matchesPattern("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}$")))
                .andExpect(jsonPath("$.data[0].accumulatedTime").value(matchesPattern("^\\d+\\.\\d{2}$")));

        // Personal records for explicit term
        mockMvc.perform(get("/api/record/{userId}/{term}", STUDENT_USER_ID, TEST_TERM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("已签退"));

        // Attended terms
        mockMvc.perform(get("/api/record/term/{userId}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0]").value(TEST_TERM));
    }

    @Test
    void enforcesDuplicateSignInSignOutWithoutSignInCooldownAndUnknownUser() throws Exception {
        insertDefaultStudent();

        // Unknown user
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2099999999}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-203));

        // Sign out when not signed in
        mockMvc.perform(post("/api/user/signOut")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-202));

        // First sign in succeeds
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // Duplicate sign in rejected (-201)
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-201));

        // Sign out then immediate sign in hits 15s cooldown (-205)
        mockMvc.perform(post("/api/user/signOut")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-205));

        // Disallowed sign-in time window (-206)
        doReturn(true).when(timeHelper).noAllSign(anyLong());
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-206));
    }

    @Test
    void concurrentDoubleSignInAllowsOnlyOneSuccessAndAtMostOneActiveRow() throws Exception {
        insertDefaultStudent();

        int threads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);

        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        userService.signIn(STUDENT_USER_ID);
                        successCount.incrementAndGet();
                    } catch (ServiceException ex) {
                        assertThat(ex.getCode()).isIn(-201, -205);
                        rejectedCount.incrementAndGet();
                    }
                    return null;
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<Void> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        Integer activeRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attendance_record WHERE user_id = ? AND status = 1",
                Integer.class,
                STUDENT_USER_ID
        );

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(rejectedCount.get()).isEqualTo(threads - 1);
        assertThat(activeRows).isEqualTo(1);
    }

    @Test
    void concurrentDoubleSignOutCreditsAttendanceTimeStrictlyOnce() throws Exception {
        insertDefaultStudent();

        long oneHourAgo = System.currentTimeMillis() - 3_600_000L;
        jdbcTemplate.update(
                "INSERT INTO attendance_record (id, user_id, `start`, `end`, status, operator_id, term, accumulated_time) "
                        + "VALUES (?, ?, ?, NULL, ?, ?, ?, NULL)",
                "concurrent_signout_rec", STUDENT_USER_ID, oneHourAgo, UserStatusEnum.ONLINE.getStatus(), STUDENT_USER_ID, TEST_TERM
        );

        int threads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger offlineRejectedCount = new AtomicInteger(0);

        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        userService.signOut(STUDENT_USER_ID);
                        successCount.incrementAndGet();
                    } catch (ServiceException ex) {
                        assertThat(ex.getCode()).isEqualTo(-202);
                        offlineRejectedCount.incrementAndGet();
                    }
                    return null;
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<Void> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        Long creditedMillis = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, TEST_CURRENT_WEEK, TEST_TERM
        );

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(offlineRejectedCount.get()).isEqualTo(threads - 1);
        assertThat(creditedMillis).isNotNull();
        assertThat(creditedMillis).isBetween(3_590_000L, 4_000_000L);
    }

    @Test
    void crossWeekSignOutCreatesMissingCurrentWeekRankWithoutNpe() throws Exception {
        insertDefaultStudent();

        // Seed rank row only for previous week (week 4), none for current week (week 5)
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                STUDENT_USER_ID, TEST_CURRENT_WEEK - 1, 7_200_000L, TEST_TERM
        );
        long oneHourAgo = System.currentTimeMillis() - 3_600_000L;
        jdbcTemplate.update(
                "INSERT INTO attendance_record (id, user_id, `start`, `end`, status, operator_id, term, accumulated_time) "
                        + "VALUES (?, ?, ?, NULL, ?, ?, ?, NULL)",
                "cross_week_rec_1", STUDENT_USER_ID, oneHourAgo, UserStatusEnum.ONLINE.getStatus(), STUDENT_USER_ID, TEST_TERM
        );

        mockMvc.perform(post("/api/user/signOut")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.week").value(TEST_CURRENT_WEEK))
                .andExpect(jsonPath("$.data.totalTime").value("1.00"))
                .andExpect(jsonPath("$.data.accumulatedTime").value("1.00"));

        Long newWeekTotal = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class,
                STUDENT_USER_ID, TEST_CURRENT_WEEK, TEST_TERM
        );
        assertThat(newWeekTotal).isNotNull();
        assertThat(newWeekTotal).isGreaterThanOrEqualTo(3_590_000L);
    }

    @Test
    void complaintForcesOnlineTargetOfflineSendsMailAndRejectsInvalidCases() throws Exception {
        insertDefaultStudent();
        long reporterId = 2023000002L;
        insertUser(reporterId, "Reporter", "软件部", "5111", "reporter@kexie.space", "rep", 23, "Java", 0);

        // Unknown target rejected (-203)
        mockMvc.perform(post("/api/user/complaint")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":2099999999,\"operatorUserId\":2023000002}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-203));

        // Offline target rejected (-204)
        mockMvc.perform(post("/api/user/complaint")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":2023000001,\"operatorUserId\":2023000002}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-204));

        // Sign in target then complaint succeeds
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(post("/api/user/complaint")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":2023000001,\"operatorUserId\":2023000002}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        Integer statusInDb = jdbcTemplate.queryForObject(
                "SELECT status FROM attendance_record WHERE user_id = ?",
                Integer.class,
                STUDENT_USER_ID
        );
        Long operatorInDb = jdbcTemplate.queryForObject(
                "SELECT operator_id FROM attendance_record WHERE user_id = ?",
                Long.class,
                STUDENT_USER_ID
        );
        assertThat(statusInDb).isEqualTo(UserStatusEnum.FORCE_OFFLINE.getStatus());
        assertThat(operatorInDb).isEqualTo(reporterId);

        verify(javaMailSender, timeout(3000).atLeastOnce()).send(any(MimeMessage.class));
    }

    @Test
    void concurrentSignOutAndComplaintAllowsStrictlyOneWinnerWithConsistentRank() throws Exception {
        insertDefaultStudent();
        long reporterId = 2023000002L;
        insertUser(reporterId, "Reporter", "软件部", "5111", "reporter@kexie.space", "rep", 23, "Java", 0);

        long oneHourAgo = System.currentTimeMillis() - 3_600_000L;
        jdbcTemplate.update(
                "INSERT INTO attendance_record (id, user_id, `start`, `end`, status, operator_id, term, accumulated_time) "
                        + "VALUES (?, ?, ?, NULL, ?, ?, ?, NULL)",
                "race_signout_complaint_rec", STUDENT_USER_ID, oneHourAgo, UserStatusEnum.ONLINE.getStatus(), STUDENT_USER_ID, TEST_TERM
        );

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean signOutWon = new AtomicBoolean(false);
        AtomicBoolean complaintWon = new AtomicBoolean(false);
        AtomicInteger rejectedCount = new AtomicInteger(0);

        try {
            Future<Void> signOutFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                try {
                    userService.signOut(STUDENT_USER_ID);
                    signOutWon.set(true);
                } catch (ServiceException ex) {
                    assertThat(ex.getCode()).isEqualTo(-202);
                    rejectedCount.incrementAndGet();
                }
                return null;
            });

            Future<Void> complaintFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                try {
                    userService.complaint(STUDENT_USER_ID, reporterId);
                    complaintWon.set(true);
                } catch (ServiceException ex) {
                    assertThat(ex.getCode()).isEqualTo(-204);
                    rejectedCount.incrementAndGet();
                }
                return null;
            });

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            signOutFuture.get(10, TimeUnit.SECONDS);
            complaintFuture.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(signOutWon.get() ^ complaintWon.get()).isTrue();
        assertThat(rejectedCount.get()).isEqualTo(1);

        Integer onlineRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attendance_record WHERE user_id = ? AND status = 1",
                Integer.class, STUDENT_USER_ID
        );
        assertThat(onlineRows).isEqualTo(0);

        Long rankTotal = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(total_time), 0) FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, TEST_CURRENT_WEEK, TEST_TERM
        );
        Integer recordStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM attendance_record WHERE id = ?",
                Integer.class, "race_signout_complaint_rec"
        );

        if (signOutWon.get()) {
            assertThat(recordStatus).isEqualTo(UserStatusEnum.OFFLINE.getStatus());
            assertThat(rankTotal).isBetween(3_590_000L, 4_000_000L);
        } else {
            assertThat(recordStatus).isEqualTo(UserStatusEnum.FORCE_OFFLINE.getStatus());
            assertThat(rankTotal).isEqualTo(0L);
        }
    }

    @Test
    void concurrentSignOutAndModifyTimePreservesBothUpdatesWithoutLostUpdate() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();

        long tenHoursMillis = 36_000_000L;
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                STUDENT_USER_ID, TEST_CURRENT_WEEK, tenHoursMillis, TEST_TERM
        );
        long oneHourAgo = System.currentTimeMillis() - 3_600_000L;
        jdbcTemplate.update(
                "INSERT INTO attendance_record (id, user_id, `start`, `end`, status, operator_id, term, accumulated_time) "
                        + "VALUES (?, ?, ?, NULL, ?, ?, ?, NULL)",
                "race_signout_modify_rec", STUDENT_USER_ID, oneHourAgo, UserStatusEnum.ONLINE.getStatus(), STUDENT_USER_ID, TEST_TERM
        );

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<Void> signOutFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                userService.signOut(STUDENT_USER_ID);
                return null;
            });

            Future<Void> modifyFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                asAdmin();
                try {
                    userService.modifyTimeInternal("add", STUDENT_USER_ID, "2.00", TEST_CURRENT_WEEK, ADMIN_USER_ID);
                } finally {
                    org.sanyuankexie.attendance.common.security.AdminAuthContext.clear();
                }
                return null;
            });

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            signOutFuture.get(10, TimeUnit.SECONDS);
            modifyFuture.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        Integer onlineRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attendance_record WHERE user_id = ? AND status = 1",
                Integer.class, STUDENT_USER_ID
        );
        assertThat(onlineRows).isEqualTo(0);

        // Expected total: 10h existing + ~1h signOut + 2h modifyTime = ~13h (46_800_000 ms)
        Long finalTotal = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, TEST_CURRENT_WEEK, TEST_TERM
        );
        assertThat(finalTotal).isNotNull();
        assertThat(finalTotal).isBetween(46_790_000L, 47_200_000L);
    }
}
