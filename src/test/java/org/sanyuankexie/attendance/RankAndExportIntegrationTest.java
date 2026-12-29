package org.sanyuankexie.attendance;

import cn.idev.excel.FastExcel;
import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.common.job.AutoSendWeekRank;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.service.AttendanceRankService;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import org.sanyuankexie.attendance.model.RankExport;
import org.sanyuankexie.attendance.model.TermRankExport;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RankAndExportIntegrationTest extends AbstractIntegrationTest {

    @Test
    void failedWorkbookGenerationDoesNotQueueAnEmptyReport() throws Exception {
        var job = new AutoSendWeekRank();
        var info = new SystemInfo();
        info.setMailTarget(ADMIN_USER_ID);
        info.setTerm(TEST_TERM);
        var executor = mock(ThreadPoolTaskExecutor.class);
        ReflectionTestUtils.setField(job, "systemInfo", info);
        ReflectionTestUtils.setField(job, "timeHelper", timeHelper);
        ReflectionTestUtils.setField(job, "attendanceRankService", mock(AttendanceRankService.class));
        ReflectionTestUtils.setField(job, "threadPoolTaskExecutor", executor);
        job.scheduleSendMail();
        verifyNoInteractions(executor);
    }

    @Test
    void historicalWeekIsNeverMarkedAsCurrentAndMustResolveToPositiveWeek() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertUser(2021000001L, "Older", "软件部", "5111", "old@kexie.space", "old", 21, "Go", 0);
        var result = mockMvc.perform(get("/api/record/export")
                        .header("Authorization", adminBearerHeader())
                        .param("term", "2022_2023_2").param("week", "5"))
                .andExpect(status().isOk()).andReturn();
        List<RankExport> rows = FastExcel.read(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))
                .head(RankExport.class).sheet("新人").doReadSync();
        assertThat(rows).singleElement().extracting(RankExport::getWeek).isEqualTo(5);
        assertThat(rows).extracting(RankExport::getId).containsExactly(ADMIN_USER_ID);
        List<RankExport> seniors = FastExcel.read(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))
                .head(RankExport.class).sheet("老人").doReadSync();
        assertThat(seniors).extracting(RankExport::getId).containsExactly(2021000001L);

        var term = mockMvc.perform(get("/api/record/export/term")
                        .header("Authorization", adminBearerHeader())
                        .param("term", "2022_2023_1").param("start_week", "1").param("end_week", "5"))
                .andExpect(status().isOk()).andReturn();
        List<TermRankExport> termRows = FastExcel.read(new ByteArrayInputStream(term.getResponse().getContentAsByteArray()))
                .head(TermRankExport.class).sheet(0).doReadSync();
        assertThat(termRows).extracting(TermRankExport::getId).containsExactly(ADMIN_USER_ID);

        mockMvc.perform(get("/api/record/export")
                        .header("Authorization", adminBearerHeader())
                        .param("term", "2022_2023_2").param("week", "-5"))
                .andExpect(jsonPath("$.code").value(-208));
    }

    @Test
    void onlineUsersAndTiedRanksUseStudentIdOrder() throws Exception {
        for (long id : List.of(2023000003L, 2023000002L, STUDENT_USER_ID)) {
            insertUser(id, "User" + id, "软件部", "5111", id + "@kexie.space", "g" + id, 23, "Java", 0);
            userService.signIn(id);
        }
        for (String endpoint : List.of("/api/record/online", "/api/record/topFive")) {
            mockMvc.perform(get(endpoint))
                    .andExpect(jsonPath("$.data.length()").value(3))
                    .andExpect(jsonPath("$.data[0].userId").value(STUDENT_USER_ID))
                    .andExpect(jsonPath("$.data[1].userId").value(2023000002L))
                    .andExpect(jsonPath("$.data[2].userId").value(2023000003L));
        }
    }

    @Test
    void topFiveSeparatesFreshmenAndSeniorsAndApplies5109ExtraSlotRule() throws Exception {
        // 1 freshman in 5109 + 5 freshmen in 5111/5108 + 1 lower ranked freshman -> topFive returns 6
        insertUser(2023000010L, "Room5109Top", "多媒体部", "5109", "u10@kexie.space", "g10", 23, "设计", 0);
        for (int i = 1; i <= 6; i++) {
            long id = 2023000010L + i;
            insertUser(id, "Fresh" + i, "软件部", "5111", "f" + i + "@kexie.space", "gf" + i, 23, "Java", 0);
        }
        // 2 seniors (grade < 23)
        insertUser(2022000011L, "Senior1", "软件部", "5111", "s1@kexie.space", "gs1", 22, "Go", 2);
        insertUser(2021000012L, "Senior2", "硬件部", "5108", "s2@kexie.space", "gs2", 21, "嵌入式", 4);

        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2023000010L, TEST_CURRENT_WEEK, 36_000_000L, TEST_TERM
        );
        for (int i = 1; i <= 6; i++) {
            long id = 2023000010L + i;
            long millis = (10L - i) * 3_600_000L;
            jdbcTemplate.update(
                    "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                    id, TEST_CURRENT_WEEK, millis, TEST_TERM
            );
        }
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2022000011L, TEST_CURRENT_WEEK, 25_200_000L, TEST_TERM
        );
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2021000012L, TEST_CURRENT_WEEK, 18_000_000L, TEST_TERM
        );

        // Freshmen: 1 in 5109 + 5 non-5109 = 6 total items
        mockMvc.perform(get("/api/record/topFive"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(6))
                .andExpect(jsonPath("$.data[0].userName").value("Room5109Top"))
                .andExpect(jsonPath("$.data[0].totalTime").value("10.00"))
                .andExpect(jsonPath("$.data[1].userName").value("Fresh1"))
                .andExpect(jsonPath("$.data[1].totalTime").value("9.00"))
                .andExpect(jsonPath("$.data[5].userName").value("Fresh5"))
                .andExpect(jsonPath("$.data[5].totalTime").value("5.00"));

        mockMvc.perform(get("/api/record/topFive").param("old-man", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].userName").value("Room5109Top"));

        // Seniors (old-man=true)
        mockMvc.perform(get("/api/record/topFive").param("old-man", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].userName").value("Senior1"))
                .andExpect(jsonPath("$.data[0].totalTime").value("7.00"))
                .andExpect(jsonPath("$.data[1].userName").value("Senior2"))
                .andExpect(jsonPath("$.data[1].totalTime").value("5.00"));
    }

    @Test
    void modifyTimeIsolatesCurrentTermFromHistoricalTermHandlesPrecisionClampingAndMissingWeek() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();

        String historicalTerm = "2022_2023_1";
        int targetWeek = 2;
        long historicalMillis = 7_200_000L; // 2.00 hours
        long currentMillis = 3_600_000L; // 1.00 hour

        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                STUDENT_USER_ID, targetWeek, historicalMillis, historicalTerm
        );
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                STUDENT_USER_ID, targetWeek, currentMillis, TEST_TERM
        );

        // 1) add 0.29 hours (no token field in body, auth via Bearer header)
        mockMvc.perform(post("/api/user/modify")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "operation", "add",
                                "userId", STUDENT_USER_ID,
                                "time", "0.29",
                                "week", targetWeek
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.totalTime").value("1.29"));

        Long afterAddCurrent = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, targetWeek, TEST_TERM
        );
        Long afterAddHistorical = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, targetWeek, historicalTerm
        );
        assertThat(afterAddCurrent).isEqualTo(4_644_000L);
        assertThat(afterAddHistorical).isEqualTo(historicalMillis);

        // 2) sub 10.0 hours -> clamps at 0 and leaves historical term untouched
        mockMvc.perform(post("/api/user/modify")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "operation", "sub",
                                "userId", STUDENT_USER_ID,
                                "time", "10.0",
                                "week", targetWeek
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.totalTime").value("0.00"));

        Long afterSubCurrent = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, targetWeek, TEST_TERM
        );
        Long afterSubHistorical = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, targetWeek, historicalTerm
        );
        assertThat(afterSubCurrent).isEqualTo(0L);
        assertThat(afterSubHistorical).isEqualTo(historicalMillis);

        // 3) set 2.5 hours -> 9_000_000 ms and leaves historical term untouched
        mockMvc.perform(post("/api/user/modify")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "operation", "set",
                                "userId", STUDENT_USER_ID,
                                "time", "2.5",
                                "week", targetWeek
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.totalTime").value("2.50"));

        Long afterSetCurrent = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, targetWeek, TEST_TERM
        );
        Long afterSetHistorical = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = ? AND term = ?",
                Long.class, STUDENT_USER_ID, targetWeek, historicalTerm
        );
        assertThat(afterSetCurrent).isEqualTo(9_000_000L);
        assertThat(afterSetHistorical).isEqualTo(historicalMillis);

        // 4) modifyTime on a past week (week 1) where no rank row exists yet
        mockMvc.perform(post("/api/user/modify")
                        .header("Authorization", adminBearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "operation", "add",
                                "userId", STUDENT_USER_ID,
                                "time", "1.5",
                                "week", 1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.week").value(1))
                .andExpect(jsonPath("$.data.totalTime").value("1.50"));

        Long weekOneTotal = jdbcTemplate.queryForObject(
                "SELECT total_time FROM attendance_rank WHERE user_id = ? AND week = 1 AND term = ?",
                Long.class, STUDENT_USER_ID, TEST_TERM
        );
        assertThat(weekOneTotal).isEqualTo(5_400_000L);

        // Verify audit record has admin operatorId and SYSTEM_TAKEN formats cleanly in record list
        Integer adminAuditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attendance_record WHERE user_id = ? AND operator_id = ?",
                Integer.class, STUDENT_USER_ID, ADMIN_USER_ID
        );
        assertThat(adminAuditCount).isEqualTo(4);

        mockMvc.perform(get("/api/record/{userId}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(4));
    }

    @Test
    void weeklyAndTermExcelExportsProduceReadableFastExcelWorkbooksAndValidateRange() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertUser(2023000002L, "ZeroHourFreshman", "硬件部", "5108", "zero@kexie.space", "zgh", 23, "嵌入式", 0);

        // StudentOne has week 1 = 3.0h, week 2 = 1.0h; ZeroHourFreshman has no rank rows
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                STUDENT_USER_ID, 1, 10_800_000L, TEST_TERM
        );
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                STUDENT_USER_ID, 2, 3_600_000L, TEST_TERM
        );
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                ADMIN_USER_ID, 2, 7_200_000L, TEST_TERM
        );

        // Weekly export
        MvcResult weeklyResult = mockMvc.perform(get("/api/record/export")
                        .header("Authorization", adminBearerHeader())
                        .param("term", TEST_TERM)
                        .param("week", "2"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx")))
                .andReturn();

        byte[] weeklyBytes = weeklyResult.getResponse().getContentAsByteArray();
        assertThat(weeklyBytes).isNotEmpty();

        List<RankExport> freshmenSheet = FastExcel.read(new ByteArrayInputStream(weeklyBytes))
                .head(RankExport.class)
                .sheet("新人")
                .doReadSync();
        List<RankExport> seniorsSheet = FastExcel.read(new ByteArrayInputStream(weeklyBytes))
                .head(RankExport.class)
                .sheet("老人")
                .doReadSync();

        assertThat(freshmenSheet).hasSize(2);
        assertThat(freshmenSheet.get(0).getId()).isEqualTo(STUDENT_USER_ID);
        assertThat(Double.parseDouble(freshmenSheet.get(0).getTotalTime())).isEqualTo(1.0);
        assertThat(freshmenSheet.get(0).getWeek()).isEqualTo(2);

        // Verify 0-hour freshman row still has non-null week == 2
        RankExport zeroFreshmanRow = freshmenSheet.stream()
                .filter(r -> 2023000002L == r.getId())
                .findFirst()
                .orElseThrow();
        assertThat(Double.parseDouble(zeroFreshmanRow.getTotalTime())).isEqualTo(0.0);
        assertThat(zeroFreshmanRow.getWeek()).isNotNull().isEqualTo(2);

        assertThat(seniorsSheet).hasSize(1);
        assertThat(seniorsSheet.get(0).getId()).isEqualTo(ADMIN_USER_ID);
        assertThat(Double.parseDouble(seniorsSheet.get(0).getTotalTime())).isEqualTo(2.0);
        assertThat(seniorsSheet.get(0).getWeek()).isEqualTo(2);

        // Term export with start_week & end_week binding
        MvcResult termResult = mockMvc.perform(get("/api/record/export/term")
                        .header("Authorization", adminBearerHeader())
                        .param("term", TEST_TERM)
                        .param("start_week", "1")
                        .param("end_week", "3"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx")))
                .andReturn();

        byte[] termBytes = termResult.getResponse().getContentAsByteArray();
        assertThat(termBytes).isNotEmpty();

        List<TermRankExport> termRows = FastExcel.read(new ByteArrayInputStream(termBytes))
                .head(TermRankExport.class)
                .sheet(0)
                .doReadSync();

        assertThat(termRows).hasSize(2);
        TermRankExport activeRow = termRows.stream()
                .filter(r -> STUDENT_USER_ID == r.getId())
                .findFirst()
                .orElseThrow();
        TermRankExport zeroRow = termRows.stream()
                .filter(r -> 2023000002L == r.getId())
                .findFirst()
                .orElseThrow();

        assertThat(Double.parseDouble(activeRow.getTotalTime())).isEqualTo(4.0);
        assertThat(activeRow.getTotalWeeks()).isEqualTo(2);
        assertThat(Double.parseDouble(activeRow.getAvgTimePerWeek())).isEqualTo(2.0);
        assertThat(Double.parseDouble(activeRow.getMaxTimePerWeek())).isEqualTo(3.0);
        assertThat(Double.parseDouble(activeRow.getMinTimePerWeek())).isEqualTo(1.0);

        assertThat(Double.parseDouble(zeroRow.getTotalTime())).isEqualTo(0.0);
        assertThat(zeroRow.getTotalWeeks()).isEqualTo(0);

        // Invalid range: start_week > end_week rejected (-208)
        mockMvc.perform(get("/api/record/export/term")
                        .header("Authorization", adminBearerHeader())
                        .param("term", TEST_TERM)
                        .param("start_week", "4")
                        .param("end_week", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-208));
    }

    @Test
    void modifyTimeRejectsInvalidHoursAndInvalidWeeksWithoutDbMutation() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();

        for (String invalidTime : List.of("-1", "1e100", "NaN", "999")) {
            mockMvc.perform(post("/api/user/modify")
                            .header("Authorization", adminBearerHeader())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "operation", "add",
                                    "userId", STUDENT_USER_ID,
                                    "time", invalidTime,
                                    "week", 2
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(-400));
        }

        for (int invalidWeek : List.of(0, 54)) {
            mockMvc.perform(post("/api/user/modify")
                            .header("Authorization", adminBearerHeader())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "operation", "add",
                                    "userId", STUDENT_USER_ID,
                                    "time", "1.0",
                                    "week", invalidWeek
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(-400));
        }

        Integer rankCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_rank", Integer.class);
        Integer recordCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_record", Integer.class);
        assertThat(rankCount).isEqualTo(0);
        assertThat(recordCount).isEqualTo(0);
    }

    @Test
    void unknownAndFutureGradesStayOnlyInFullRankAndEqualHoursHaveStableOrder() throws Exception {
        Integer[] grades = {null, 24, 2022, 2023, 22, 23};
        for (int i = grades.length - 1; i >= 0; i--) {
            long id = 2023000300L + i;
            insertUser(id, "Member" + i, "软件部", "5111", i + "@example.org", null, grades[i], "Java", 0);
            jdbcTemplate.update("INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                    id, TEST_CURRENT_WEEK, 3600000, TEST_TERM);
        }
        mockMvc.perform(get("/api/record/rank"))
                .andExpect(jsonPath("$.data.length()").value(6))
                .andExpect(jsonPath("$.data[0].userName").value("Member0"))
                .andExpect(jsonPath("$.data[0].senior").doesNotExist())
                .andExpect(jsonPath("$.data[1].senior").doesNotExist());
        mockMvc.perform(get("/api/record/rank").param("scope", "freshman"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].userName").value("Member3"))
                .andExpect(jsonPath("$.data[1].userName").value("Member5"));
        mockMvc.perform(get("/api/record/rank").param("scope", "senior"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].userName").value("Member2"))
                .andExpect(jsonPath("$.data[1].userName").value("Member4"));
        mockMvc.perform(get("/api/record/topFive"))
                .andExpect(jsonPath("$.data.length()").value(2));
        mockMvc.perform(get("/api/record/topFive").param("old-man", "true"))
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void fullRankReturnsAllActiveMembersWithoutLimitAndFiltersByScope() throws Exception {
        for (int i = 1; i <= 12; i++) {
            long id = 2023000100L + i;
            String location = i == 1 ? "5109" : "5111";
            insertUser(id, "Fresh" + i, "软件部", location, "fr" + i + "@kexie.space", "gfr" + i, 23, "Java", 0);
            long hours = 15L - i;
            jdbcTemplate.update(
                    "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                    id, TEST_CURRENT_WEEK, hours * 3_600_000L, TEST_TERM
            );
        }

        insertUser(2022000201L, "SeniorTop", "软件部", "5111", "st@kexie.space", "gst", 22, "Go", 2);
        insertUser(2022000202L, "SeniorMid", "硬件部", "5108", "sm@kexie.space", "gsm", 22, "嵌入式", 2);
        insertUser(2021000203L, "SeniorLow", "多媒体部", "5109", "sl@kexie.space", "gsl", 21, "设计", 4);
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2022000201L, TEST_CURRENT_WEEK, 16L * 3_600_000L, TEST_TERM
        );
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2022000202L, TEST_CURRENT_WEEK, 37_800_000L, TEST_TERM
        );
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2021000203L, TEST_CURRENT_WEEK, 2L * 3_600_000L, TEST_TERM
        );

        insertUser(2023000199L, "ZeroFresh", "软件部", "5111", "zf@kexie.space", "gzf", 23, "Java", 0);
        insertUser(2022000299L, "ZeroSenior", "软件部", "5111", "zs@kexie.space", "gzs", 22, "Go", 2);
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2023000199L, TEST_CURRENT_WEEK, 0L, TEST_TERM
        );
        jdbcTemplate.update(
                "INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, ?, ?, ?)",
                2022000299L, TEST_CURRENT_WEEK, 0L, TEST_TERM
        );

        MvcResult allResult = mockMvc.perform(get("/api/record/rank"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(15))
                .andExpect(jsonPath("$.data[0].userId").value(2022000201L))
                .andExpect(jsonPath("$.data[0].totalTime").value("16.00"))
                .andExpect(jsonPath("$.data[0].senior").value(true))
                .andExpect(jsonPath("$.data[1].userId").value(2023000101L))
                .andExpect(jsonPath("$.data[1].totalTime").value("14.00"))
                .andExpect(jsonPath("$.data[1].senior").value(false))
                .andExpect(jsonPath("$.data[5].userId").value(2022000202L))
                .andExpect(jsonPath("$.data[5].totalTime").value("10.50"))
                .andExpect(jsonPath("$.data[5].senior").value(true))
                .andExpect(jsonPath("$.data[14].userId").value(2021000203L))
                .andExpect(jsonPath("$.data[14].totalTime").value("2.00"))
                .andExpect(jsonPath("$.data[14].senior").value(true))
                .andReturn();

        var allData = objectMapper.readTree(allResult.getResponse().getContentAsString()).get("data");
        double prevHours = Double.MAX_VALUE;
        int seniorCount = 0;
        int freshmanCount = 0;
        for (var node : allData) {
            double hours = Double.parseDouble(node.get("totalTime").asText());
            assertThat(hours).isGreaterThan(0.0).isLessThanOrEqualTo(prevHours);
            prevHours = hours;
            long uid = node.get("userId").asLong();
            assertThat(uid).isNotIn(2023000199L, 2022000299L);
            if (node.get("senior").asBoolean()) {
                seniorCount++;
            } else {
                freshmanCount++;
            }
        }
        assertThat(seniorCount).isEqualTo(3);
        assertThat(freshmanCount).isEqualTo(12);

        MvcResult freshmanResult = mockMvc.perform(get("/api/record/rank").param("scope", "freshman"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(12))
                .andExpect(jsonPath("$.data[0].userId").value(2023000101L))
                .andExpect(jsonPath("$.data[11].userId").value(2023000112L))
                .andReturn();
        for (var node : objectMapper.readTree(freshmanResult.getResponse().getContentAsString()).get("data")) {
            assertThat(node.get("senior").asBoolean()).isFalse();
        }

        MvcResult seniorResult = mockMvc.perform(get("/api/record/rank").param("scope", "senior"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].userId").value(2022000201L))
                .andExpect(jsonPath("$.data[1].userId").value(2022000202L))
                .andExpect(jsonPath("$.data[2].userId").value(2021000203L))
                .andReturn();
        for (var node : objectMapper.readTree(seniorResult.getResponse().getContentAsString()).get("data")) {
            assertThat(node.get("senior").asBoolean()).isTrue();
        }
    }
}
