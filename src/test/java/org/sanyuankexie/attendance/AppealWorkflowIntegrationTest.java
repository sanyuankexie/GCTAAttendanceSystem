package org.sanyuankexie.attendance;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.common.DTO.UserStatusEnum;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AppealWorkflowIntegrationTest extends AbstractIntegrationTest {

    private void insertAttendanceRecord(String recordId, long userId) {
        long now = System.currentTimeMillis();
        jdbcTemplate.update(
                "INSERT INTO attendance_record (id, user_id, `start`, `end`, status, operator_id, term, accumulated_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, NULL)",
                recordId, userId, now - 3_600_000L, now, UserStatusEnum.OFFLINE.getStatus(), userId, TEST_TERM
        );
    }

    private Map<String, Object> buildAppealPayload(String signRecordId, String requireAddTime, String reason) {
        Map<String, Object> payload = new HashMap<>();
        if (signRecordId != null) {
            payload.put("signRecordId", signRecordId);
        }
        payload.put("appealUser", Map.of(
                "id", STUDENT_USER_ID,
                "name", "StudentOne",
                "dept", "软件部",
                "location", "5111",
                "email", "student1@kexie.space",
                "learn", "后端开发"
        ));
        payload.put("requireAddTime", requireAddTime);
        payload.put("appealImageUrls", List.of("https://cdn.test.local/data/test-bucket/proof.png"));
        payload.put("reason", reason);
        return payload;
    }

    @Test
    void onlyCurrentForcedSignOutsWithoutAnActiveAppealShowTheAppealAction() throws Exception {
        insertDefaultStudent();
        insertAttendanceRecord("current", STUDENT_USER_ID);
        insertAttendanceRecord("previous", STUDENT_USER_ID);
        jdbcTemplate.update("UPDATE attendance_record SET status = ?", UserStatusEnum.FORCE_OFFLINE.getStatus());
        jdbcTemplate.update("UPDATE attendance_record SET term = '2022_2023_2' WHERE id = 'previous'");

        mockMvc.perform(get("/api/record/{userId}/{term}", STUDENT_USER_ID, "2022_2023_2"))
                .andExpect(jsonPath("$.data[0].canAppeal").value(false));
        mockMvc.perform(get("/api/record/{userId}/{term}", STUDENT_USER_ID, TEST_TERM))
                .andExpect(jsonPath("$.data[0].canAppeal").value(true));
        mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildAppealPayload("current", "1", "Network"))))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/record/{userId}", STUDENT_USER_ID))
                .andExpect(jsonPath("$.data[0].canAppeal").value(false));
        jdbcTemplate.update("UPDATE appeal_record SET status = 2");
        mockMvc.perform(get("/api/record/{userId}", STUDENT_USER_ID))
                .andExpect(jsonPath("$.data[0].canAppeal").value(true));
    }

    @Test
    void historicalAppealCannotBeSubmittedOrCreditTheCurrentTerm() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertAttendanceRecord("previous", STUDENT_USER_ID);
        jdbcTemplate.update("UPDATE attendance_record SET term = '2022_2023_2' WHERE id = 'previous'");
        mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildAppealPayload("previous", "1", "Network"))))
                .andExpect(jsonPath("$.code").value(-400));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM appeal_record", Integer.class)).isZero();

        String appealId = "previous-pending";
        jdbcTemplate.update("""
                INSERT INTO appeal_record (id, sign_record_id, appeal_user_id, require_add_time, appeal_time, term)
                VALUES (?, 'previous', ?, '1', ?, '2022_2023_2')
                """, appealId, STUDENT_USER_ID, System.currentTimeMillis());
        mockMvc.perform(post("/api/appeal/dealAppeal")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("dealAppealId", appealId, "result", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM appeal_record", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_rank", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_record", Integer.class)).isOne();
    }

    @Test
    void concurrentUploadsForOneRecordCreateOnlyOnePendingAppeal() throws Exception {
        insertDefaultStudent();
        insertAttendanceRecord("shared", STUDENT_USER_ID);
        String body = objectMapper.writeValueAsString(buildAppealPayload("shared", "1", "Network"));
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(6)) {
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    var response = mockMvc.perform(post("/api/appeal/uploadAppeal")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isOk()).andReturn().getResponse();
                    return objectMapper.readTree(response.getContentAsByteArray()).required("code").intValue();
                }));
            }
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (var result : results) {
                codes.add(result.get(10, TimeUnit.SECONDS));
            }
            assertThat(codes).containsExactlyInAnyOrder(0, -400, -400, -400, -400, -400);
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM appeal_record", Integer.class)).isOne();
    }

    @Test
    void submitPaginateApproveAndEnforceIdempotencyWithoutOperatorIdInBody() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertAttendanceRecord("rec_123", STUDENT_USER_ID);

        // Submit appeal
        MvcResult uploadResult = mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildAppealPayload("rec_123", "1.5", "Network drop"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").isString())
                .andReturn();

        String appealId = objectMapper.readTree(uploadResult.getResponse().getContentAsString())
                .get("data").asText();

        // Department manager (role == 2 for 软件部) receives async reminder email
        verify(javaMailSender, timeout(3000).atLeastOnce()).send(any(MimeMessage.class));

        // Paginate query with huge pageSize=999999 must be capped at 100 safely
        mockMvc.perform(get("/api/appeal/getAppeal")
                        .header("Authorization", adminBearerHeader())
                        .param("pageNum", "1")
                        .param("pageSize", "999999")
                        .param("status", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(100))
                .andExpect(jsonPath("$.data.records[0].id").value(appealId))
                .andExpect(jsonPath("$.data.records[0].appealUser.id").value(STUDENT_USER_ID))
                .andExpect(jsonPath("$.data.records[0].appealImageUrls[0]").value("https://cdn.test.local/data/test-bucket/proof.png"));

        // Approve appeal WITHOUT operatorId and WITHOUT realAddTime (falls back to requireAddTime = 1.5)
        mockMvc.perform(post("/api/appeal/dealAppeal")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "dealAppealId", appealId,
                                "result", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // Verify operatorId derived from JWT admin user, status == 1, realAddTime == "1.5"
        Map<String, Object> dealtRow = jdbcTemplate.queryForMap(
                "SELECT status, operator_id, real_add_time FROM appeal_record WHERE id = ?",
                appealId
        );
        assertThat(((Number) dealtRow.get("status")).intValue()).isEqualTo(1);
        assertThat(((Number) dealtRow.get("operator_id")).longValue()).isEqualTo(ADMIN_USER_ID);
        assertThat(dealtRow.get("real_add_time")).isEqualTo("1.5");

        // Verify 1.5h = 5_400_000 ms added to attendance_rank
        Long totalTimeAfterFirstDeal = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, TEST_CURRENT_WEEK, TEST_TERM
        );
        assertThat(totalTimeAfterFirstDeal).isEqualTo(5_400_000L);

        // P0 Idempotency regression: re-submitting dealAppeal returns -409 and does NOT add hours again
        mockMvc.perform(post("/api/appeal/dealAppeal")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "dealAppealId", appealId,
                                "result", true,
                                "realAddTime", "5.0"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-409));

        Long totalTimeAfterDuplicateDeal = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, TEST_CURRENT_WEEK, TEST_TERM
        );
        assertThat(totalTimeAfterDuplicateDeal).isEqualTo(5_400_000L);
    }

    @Test
    void rejectAppealSetsStatus2AndFailedReasonWithoutAddingHoursAndBlocksRedeal() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertAttendanceRecord("rec_123", STUDENT_USER_ID);

        MvcResult uploadResult = mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildAppealPayload("rec_123", "2.0", "Claimed extra time"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();

        String appealId = objectMapper.readTree(uploadResult.getResponse().getContentAsString())
                .get("data").asText();

        mockMvc.perform(post("/api/appeal/dealAppeal")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "dealAppealId", appealId,
                                "result", false,
                                "failedReason", "Insufficient proof"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        Map<String, Object> rejectedRow = jdbcTemplate.queryForMap(
                "SELECT status, operator_id, failed_reason, real_add_time FROM appeal_record WHERE id = ?",
                appealId
        );
        assertThat(((Number) rejectedRow.get("status")).intValue()).isEqualTo(2);
        assertThat(((Number) rejectedRow.get("operator_id")).longValue()).isEqualTo(ADMIN_USER_ID);
        assertThat(rejectedRow.get("failed_reason")).isEqualTo("Insufficient proof");
        assertThat(rejectedRow.get("real_add_time")).isNull();

        Integer rankCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attendance_rank WHERE user_id = ?",
                Integer.class, STUDENT_USER_ID
        );
        assertThat(rankCount).isEqualTo(0);

        // Re-dealing an already-rejected appeal returns -409 and adds zero hours
        mockMvc.perform(post("/api/appeal/dealAppeal")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "dealAppealId", appealId,
                                "result", true,
                                "realAddTime", "2.0"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-409));

        Integer rankCountAfterRedeal = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attendance_rank WHERE user_id = ?",
                Integer.class, STUDENT_USER_ID
        );
        assertThat(rankCountAfterRedeal).isEqualTo(0);
    }

    @Test
    void concurrentDealAppealAllowsStrictlyOneSuccessAndCreditsHoursAtMostOnce() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertAttendanceRecord("rec_concurrent_deal", STUDENT_USER_ID);

        MvcResult uploadResult = mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload("rec_concurrent_deal", "1.5", "Concurrent deal race")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();

        String appealId = objectMapper.readTree(uploadResult.getResponse().getContentAsString())
                .get("data").asText();
        String adminHeader = adminBearerHeader();

        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final boolean approve = (i % 2 == 0);
                Map<String, Object> body = approve
                        ? Map.of("dealAppealId", appealId, "result", true, "realAddTime", "1.5")
                        : Map.of("dealAppealId", appealId, "result", false, "failedReason", "Rejected concurrently");
                String payload = objectMapper.writeValueAsString(body);

                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    MvcResult result = mockMvc.perform(post("/api/appeal/dealAppeal")
                                    .header("Authorization", adminHeader)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andExpect(status().isOk())
                            .andReturn();
                    int code = objectMapper.readTree(result.getResponse().getContentAsString())
                            .get("code").asInt();
                    if (code == 0) {
                        successCount.incrementAndGet();
                    } else if (code == -409) {
                        conflictCount.incrementAndGet();
                    } else {
                        throw new AssertionError("Unexpected dealAppeal code: " + code);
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

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(threads - 1);

        Integer finalStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM appeal_record WHERE id = ?",
                Integer.class, appealId
        );
        Long totalTime = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(total_time), 0) FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, TEST_CURRENT_WEEK, TEST_TERM
        );

        assertThat(finalStatus).isIn(1, 2);
        if (finalStatus == 1) {
            assertThat(totalTime).isEqualTo(5_400_000L);
        } else {
            assertThat(totalTime).isEqualTo(0L);
        }
    }

    @Test
    void uploadAppealRejectsCrossUserDuplicateNonexistentSignRecordAndInvalidHoursWhileAllowingBlankOrNullSignRecordId()
            throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        long otherStudentId = 2023000002L;
        insertUser(otherStudentId, "StudentTwo", "软件部", "5111", "s2@kexie.space", "s2-gh", 23, "Java", 0);

        insertAttendanceRecord("rec_student_a", STUDENT_USER_ID);
        insertAttendanceRecord("rec_student_b", otherStudentId);

        // Cross-user signRecordId rejected
        mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload("rec_student_b", "1.0", "Other student's record")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Nonexistent signRecordId rejected
        mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload("rec_does_not_exist", "1.0", "Missing record")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Invalid hours rejected
        for (String invalidHours : List.of("-1", "1e100", "NaN")) {
            mockMvc.perform(post("/api/appeal/uploadAppeal")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    buildAppealPayload("rec_student_a", invalidHours, "Invalid hours")
                            )))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(-400));
        }

        // Valid appeal referencing student A's own record succeeds
        MvcResult firstAppealResult = mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload("rec_student_a", "1.0", "First valid appeal")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        String firstAppealId = objectMapper.readTree(firstAppealResult.getResponse().getContentAsString())
                .get("data").asText();

        // Second appeal for same signRecordId while first is pending -> rejected
        mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload("rec_student_a", "1.0", "Duplicate pending appeal")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Approve the first appeal
        mockMvc.perform(post("/api/appeal/dealAppeal")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "dealAppealId", firstAppealId,
                                "result", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // Second appeal for same signRecordId after approval -> rejected
        mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload("rec_student_a", "1.0", "Duplicate approved appeal")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Blank signRecordId works cleanly and stores NULL
        MvcResult blankResult = mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload("   ", "1.0", "Blank sign record id")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        String blankAppealId = objectMapper.readTree(blankResult.getResponse().getContentAsString())
                .get("data").asText();
        String storedBlankSignId = jdbcTemplate.queryForObject(
                "SELECT sign_record_id FROM appeal_record WHERE id = ?",
                String.class, blankAppealId
        );
        assertThat(storedBlankSignId).isNull();

        // Null/omitted signRecordId works cleanly and stores NULL
        MvcResult nullResult = mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                buildAppealPayload(null, "1.0", "Null sign record id")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        String nullAppealId = objectMapper.readTree(nullResult.getResponse().getContentAsString())
                .get("data").asText();
        String storedNullSignId = jdbcTemplate.queryForObject(
                "SELECT sign_record_id FROM appeal_record WHERE id = ?",
                String.class, nullAppealId
        );
        assertThat(storedNullSignId).isNull();
    }
}
