package org.sanyuankexie.attendance;

import cn.idev.excel.FastExcel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.model.RankExport;
import org.sanyuankexie.attendance.model.TermRankExport;
import org.sanyuankexie.attendance.model.User;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DepartmentScopeTest extends AbstractIntegrationTest {
    private static final long MINISTER = 2022000002L;
    private static final long OTHER = 2023000002L;
    private static final long NEW = 2023000003L;
    private String bearer;

    @BeforeEach
    void setUpDepartments() {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertUser(MINISTER, "Minister", "软件部", "5111", "m@example.org", null, 22, "Java", 0);
        insertUser(OTHER, "Outside", "硬件部", "5108", "o@example.org", null, 23, "C", 0);
        bearer = ministerBearer(MINISTER, "软件部");
    }

    private void forbidden(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request.header("Authorization", bearer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(-403));
    }

    private MockHttpServletRequestBuilder save(long id, String dept) {
        return post("/api/user/addSingleUser").param("id", String.valueOf(id))
                .param("dept", dept).param("name", "Updated").param("location", "5111")
                .param("grade", "23").param("learn", "Java").param("email", "member@example.org");
    }

    @Test
    void gradeFilterDistinguishesShortAndFullYears() throws Exception {
        insertUser(NEW, "FullYear", "软件部", "5111", "full@example.org", null, 2023, "Java", 0);
        mockMvc.perform(get("/api/admin/members").header("Authorization", bearer)
                        .param("grade", "23").param("id", "2023"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(STUDENT_USER_ID));
    }

    @Test
    void memberAndLogPaginationUseTheAuthenticatedScope() throws Exception {
        forbidden(get("/api/admin/members").param("dept", "硬件部"));
        mockMvc.perform(get("/api/admin/members").header("Authorization", bearer)
                        .param("grade", "23").param("size", "1"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(STUDENT_USER_ID));
        mockMvc.perform(get("/api/admin/members").header("Authorization", adminBearerHeader())
                        .param("grade", "23").param("size", "1"))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(1));

        mockMvc.perform(save(NEW, "软件部").header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(save(OTHER, "硬件部").header("Authorization", adminBearerHeader()))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/admin/logs").header("Authorization", bearer)
                        .param("operatorId", String.valueOf(ADMIN_USER_ID)))
                .andExpect(jsonPath("$.data.records[0].action").value("新增成员"))
                .andExpect(jsonPath("$.data.records[*].operatorId",
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is((int) MINISTER))));
        mockMvc.perform(get("/api/admin/logs").header("Authorization", adminBearerHeader()))
                .andExpect(jsonPath("$.data.records[0].operatorId").value(ADMIN_USER_ID))
                .andExpect(jsonPath("$.data.records[1].operatorId").value(MINISTER));
    }

    @Test
    void checksBothCurrentAndProposedDepartmentAndRejectsMixedDeletes() throws Exception {
        forbidden(save(NEW, "硬件部"));
        forbidden(save(OTHER, "软件部"));
        forbidden(save(STUDENT_USER_ID, "硬件部"));
        forbidden(delete("/api/user/delete").param("ids", STUDENT_USER_ID + "," + OTHER));
        assertThat(userService.getUserByUserId(NEW)).isNull();
        assertThat(userService.getUserByUserId(OTHER).getDept()).isEqualTo("硬件部");
        assertThat(userService.getUserByUserId(STUDENT_USER_ID).getDept()).isEqualTo("软件部");

        mockMvc.perform(save(NEW, "软件部").header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(save(STUDENT_USER_ID, "软件部").header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(delete("/api/user/delete").param("ids", String.valueOf(NEW))
                        .header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(userService.getUserByUserId(NEW)).isNull();
        assertThat(userService.getUserByUserId(STUDENT_USER_ID).getName()).isEqualTo("Updated");
        assertThat(jdbcTemplate.queryForList("SELECT action FROM admin_log WHERE operator_id = ? ORDER BY id",
                String.class, MINISTER)).containsSubsequence("新增成员", "更新成员", "删除成员");
    }

    @Test
    void editingARemovedMemberDoesNotRecreateThem() throws Exception {
        mockMvc.perform(save(NEW, "软件部").header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(save(NEW, "软件部").param("updateOnly", "true").header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(delete("/api/user/delete").param("ids", String.valueOf(NEW)).header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(save(NEW, "软件部").param("updateOnly", "true").header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(-400))
                .andExpect(jsonPath("$.msg").value("成员已移除，请刷新列表"));
        assertThat(userService.getUserByUserId(NEW)).isNull();
        mockMvc.perform(save(NEW, "软件部").header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(userService.getUserByUserId(NEW)).isNotNull();
    }

    @Test
    void onlyGlobalAdminsMayRestoreMembersWithHistoricalRecords() throws Exception {
        long rankOnly = NEW + 1;
        long appealOnly = NEW + 2;
        jdbcTemplate.update("INSERT INTO attendance_record (id, user_id, status, term) VALUES ('old', ?, 0, ?)",
                NEW, TEST_TERM);
        jdbcTemplate.update("INSERT INTO attendance_rank (user_id, week, total_time, term) VALUES (?, 1, 10, ?)",
                rankOnly, TEST_TERM);
        jdbcTemplate.update("""
                INSERT INTO appeal_record (id, appeal_user_id, require_add_time, status, appeal_time, term)
                VALUES ('old', ?, '1', 0, 1, ?)
                """, appealOnly, TEST_TERM);
        for (long id : List.of(NEW, rankOnly, appealOnly)) {
            forbidden(save(id, "软件部"));
            assertThat(userService.getUserByUserId(id)).isNull();
            mockMvc.perform(save(id, "硬件部").header("Authorization", adminBearerHeader()))
                    .andExpect(jsonPath("$.code").value(0));
        }
        mockMvc.perform(get("/api/appeal/getAppeal").header("Authorization", bearer))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void ministerCannotClaimReservedAdminIdOrChangeAdminContactDetails() throws Exception {
        insertAccount(NEW, 1, null);
        forbidden(save(NEW, "软件部"));
        assertThat(userService.getUserByUserId(NEW)).isNull();
        mockMvc.perform(save(NEW, "软件部").header("Authorization", adminBearerHeader()))
                .andExpect(jsonPath("$.code").value(0));
        jdbcTemplate.update("UPDATE admin_account SET enabled = FALSE WHERE user_id = ?", NEW);
        forbidden(post("/api/user/addSingleUser").param("id", String.valueOf(NEW))
                .param("dept", "软件部").param("name", "Renamed").param("location", "5111")
                .param("grade", "23").param("learn", "Java").param("email", "member@example.org"));
        mockMvc.perform(post("/api/user/addSingleUser").param("id", String.valueOf(NEW))
                        .param("dept", "软件部").param("name", "Updated").param("location", "5108")
                        .param("grade", "23").param("learn", "Java").param("email", "member@example.org")
                        .header("Authorization", bearer))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(userService.getUserByUserId(NEW).getLocation()).isEqualTo("5108");
        forbidden(save(MINISTER, "软件部"));

        User first = userService.getUserByUserId(STUDENT_USER_ID);
        first.setName("Changed");
        User admin = userService.getUserByUserId(ADMIN_USER_ID);
        admin.setEmail("changed@example.org");
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        FastExcel.write(file, User.class).sheet("成员").doWrite(List.of(first, admin));
        forbidden(multipart("/api/user/import").file(new MockMultipartFile(
                "user", "members.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                file.toByteArray())));
        assertThat(userService.getUserByUserId(STUDENT_USER_ID).getName()).isEqualTo("StudentOne");
        assertThat(userService.getUserByUserId(ADMIN_USER_ID).getEmail()).isEqualTo("admin@kexie.space");
    }

    @Test
    void evenPresidiumCannotRemoveAMemberWithADisabledAdminAccount() throws Exception {
        jdbcTemplate.update("UPDATE admin_account SET enabled = FALSE WHERE user_id = ?", MINISTER);
        mockMvc.perform(delete("/api/user/delete").param("ids", String.valueOf(MINISTER))
                        .header("Authorization", adminBearerHeader()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(-403));
        assertThat(userService.getUserByUserId(MINISTER)).isNotNull();
    }

    @Test
    void excelCannotDisguiseAnExistingMemberAndRollsBackEarlierRows() throws Exception {
        User first = userService.getUserByUserId(STUDENT_USER_ID);
        first.setName("Changed");
        User outside = userService.getUserByUserId(OTHER);
        outside.setDept("软件部");
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        FastExcel.write(file, User.class).sheet("成员").doWrite(List.of(first, outside));
        forbidden(multipart("/api/user/import").file(new MockMultipartFile(
                "user", "members.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                file.toByteArray())));
        assertThat(userService.getUserByUserId(STUDENT_USER_ID).getName()).isEqualTo("StudentOne");
        assertThat(userService.getUserByUserId(OTHER).getDept()).isEqualTo("硬件部");
    }

    @Test
    void scopesAppealTotalsDecisionsAndTimeChanges() throws Exception {
        for (long id : List.of(STUDENT_USER_ID, OTHER)) {
            jdbcTemplate.update("""
                    INSERT INTO appeal_record (id, appeal_user_id, require_add_time, appeal_time, status, term)
                    VALUES (?, ?, '1', 1, 0, ?)
                    """, "appeal" + id, id, TEST_TERM);
        }
        mockMvc.perform(get("/api/appeal/getAppeal").header("Authorization", bearer))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].appealUser.id").value(STUDENT_USER_ID));
        forbidden(get("/api/appeal/getAppeal").param("department", "硬件部"));
        for (boolean result : List.of(true, false)) {
            forbidden(post("/api/appeal/dealAppeal").contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsBytes(Map.of("dealAppealId", "appeal" + OTHER, "result", result))));
        }
        forbidden(post("/api/user/modify").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(Map.of("operation", "add", "time", "1", "userId", OTHER))));
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM appeal_record WHERE appeal_user_id = ?",
                Integer.class, OTHER)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_rank", Integer.class)).isZero();
        mockMvc.perform(post("/api/appeal/dealAppeal").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "dealAppealId", "appeal" + STUDENT_USER_ID, "result", true))))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(jdbcTemplate.queryForObject("SELECT total_time FROM attendance_rank WHERE user_id = ?",
                Long.class, STUDENT_USER_ID)).isEqualTo(3_600_000);
    }

    @Test
    void memberWeekAndTermExportsOnlyContainTheMinistersDepartment() throws Exception {
        insertUser(2022000003L, "OutsideSenior", "硬件部", "5108", "s@example.org", null, 22, "C", 0);
        String csv = mockMvc.perform(get("/api/user/export").header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("StudentOne", "Minister").doesNotContain("Outside");

        byte[] weekly = mockMvc.perform(get("/api/record/export").param("week", "1")
                        .header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<RankExport> freshmen = FastExcel.read(new ByteArrayInputStream(weekly))
                .head(RankExport.class).sheet("新人").doReadSync();
        List<RankExport> seniors = FastExcel.read(new ByteArrayInputStream(weekly))
                .head(RankExport.class).sheet("老人").doReadSync();
        assertThat(freshmen).extracting(RankExport::getId).containsExactly(STUDENT_USER_ID);
        assertThat(seniors).extracting(RankExport::getId).containsExactlyInAnyOrder(ADMIN_USER_ID, MINISTER);

        byte[] term = mockMvc.perform(get("/api/record/export/term")
                        .param("start_week", "1").param("end_week", "3").header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<TermRankExport> rows = FastExcel.read(new ByteArrayInputStream(term))
                .head(TermRankExport.class).sheet(0).doReadSync();
        assertThat(rows).extracting(TermRankExport::getId).containsExactly(STUDENT_USER_ID);
    }
}
