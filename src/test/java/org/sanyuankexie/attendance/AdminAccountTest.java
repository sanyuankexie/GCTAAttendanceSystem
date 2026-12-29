package org.sanyuankexie.attendance;

import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.service.AdminService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminAccountTest extends AbstractIntegrationTest {
    private static final String BASE = "/api/admin/accounts";
    private static final String TARGET = BASE + "/" + STUDENT_USER_ID;
    private static final long ROOT = 2024999999L;
    private static final String INITIAL = "bootstrap-passphrase";
    private static final String NEW = "independent-password";

    @Autowired AdminService admins;

    private ResultActions request(MockHttpServletRequestBuilder req, String bearer, Object body) throws Exception {
        if (bearer != null) req.header("Authorization", bearer);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(body));
        return mockMvc.perform(req);
    }

    private ResultActions login(long id, String password) throws Exception {
        return request(post("/api/user/login"), null, Map.of("id", id, "password", password));
    }

    private String bearer(long id, String password) throws Exception {
        var response = login(id, password).andExpect(jsonPath("$.code").value(0)).andReturn().getResponse();
        return "Bearer " + objectMapper.readTree(response.getContentAsByteArray()).get("data").asText();
    }

    private String setupRoot() throws Exception {
        admins.bootstrap(ROOT, INITIAL);
        return bearer(ROOT, INITIAL);
    }

    private void revoked(String token) throws Exception {
        request(get("/api/admin/me"), token, null).andExpect(status().isUnauthorized());
    }

    @Test
    void bootstrapWorksOnceOnEmptyDatabaseAndLegacyRolesDoNotGrantAccess() throws Exception {
        String token = setupRoot();
        admins.bootstrap(ADMIN_USER_ID, NEW);
        insertUser(ADMIN_USER_ID, "Old", "软件部", "5111", "old@example.com", null, 22, "Java", 1);
        login(ADMIN_USER_ID, NEW).andExpect(jsonPath("$.code").value(-100));
        login(ADMIN_USER_ID, TEST_ADMIN_PASSWORD).andExpect(jsonPath("$.code").value(-100));
        request(get(BASE), token, null).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("初始管理员"))
                .andExpect(jsonPath("$.data[0].passwordHash").doesNotExist());
        request(delete(BASE + "/" + ROOT), token, null).andExpect(status().isForbidden());
        request(put(BASE + "/" + ROOT), token, Map.of("enabled", false, "role", 2))
                .andExpect(status().isForbidden());
        request(get(BASE), null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void onlySuperCanManageAndRecreatingAnAccountDoesNotRestoreItsTokens() throws Exception {
        String root = setupRoot();
        insertDefaultStudent();
        insertDefaultAdmin();
        var create = Map.of("role", 3, "dept", "软件部", "id", STUDENT_USER_ID, "password", NEW);
        request(post(BASE), adminBearerHeader(), create).andExpect(status().isForbidden());
        request(post(BASE), root, create).andExpect(jsonPath("$.code").value(0));
        String minister = bearer(STUDENT_USER_ID, NEW);
        request(get(BASE), minister, null).andExpect(status().isForbidden());
        request(get("/api/admin/me"), minister, null).andExpect(jsonPath("$.data.dept").value("软件部"));
        request(put(TARGET), root, Map.of("role", 2, "enabled", true)).andExpect(jsonPath("$.code").value(0));
        revoked(minister);
        String presidium = bearer(STUDENT_USER_ID, NEW);
        request(put(TARGET), root, Map.of("role", 2, "enabled", false)).andExpect(jsonPath("$.code").value(0));
        revoked(presidium);
        login(STUDENT_USER_ID, NEW).andExpect(jsonPath("$.code").value(-100));
        request(delete(TARGET), root, null).andExpect(jsonPath("$.code").value(0));
        request(post(BASE), root, create).andExpect(jsonPath("$.code").value(0));
        revoked(minister);
        assertThat(userService.getUserByUserId(STUDENT_USER_ID)).isNotNull();
    }

    @Test
    void resetAndChangePasswordRevokeAllSessionsAndDoNotLogSecrets() throws Exception {
        String root = setupRoot();
        insertDefaultAdmin();
        request(put(BASE + "/" + ADMIN_USER_ID + "/password"), root, Map.of("password", NEW))
                .andExpect(jsonPath("$.code").value(0));
        revoked(adminBearerHeader());
        String next = bearer(ADMIN_USER_ID, NEW);
        request(put("/api/admin/password"), next, Map.of("oldPassword", "wrong", "password", INITIAL))
                .andExpect(jsonPath("$.code").value(-207));
        request(put("/api/admin/password"), next, Map.of("oldPassword", NEW, "password", "密".repeat(25)))
                .andExpect(jsonPath("$.code").value(-400));
        request(put("/api/admin/password"), next, Map.of("oldPassword", NEW, "password", INITIAL))
                .andExpect(jsonPath("$.code").value(0));
        revoked(next);
        login(ADMIN_USER_ID, NEW).andExpect(jsonPath("$.code").value(-100));
        bearer(ADMIN_USER_ID, INITIAL);
        assertThat(jdbcTemplate.queryForObject("SELECT password_hash FROM admin_account WHERE user_id=?",
                String.class, ADMIN_USER_ID)).startsWith("$2");
        String logs = request(get("/api/admin/logs"), root, null).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(logs).contains("重置密码", "修改个人密码").doesNotContain(NEW, INITIAL);
    }

    @Test
    void legacyRoleCannotGrantAccessAndChangingManagedDepartmentRevokesSessions() throws Exception {
        String root = setupRoot();
        insertDefaultStudent();
        request(post(BASE), root, Map.of("role", 3, "id", STUDENT_USER_ID, "password", NEW))
                .andExpect(jsonPath("$.code").value(-400));
        request(post(BASE), root, Map.of("role", 3, "id", STUDENT_USER_ID, "password", NEW, "dept", "软件部"))
                .andExpect(jsonPath("$.code").value(0));
        String minister = bearer(STUDENT_USER_ID, NEW);
        jdbcTemplate.update("UPDATE `user` SET role=1 WHERE id=?", STUDENT_USER_ID);
        request(get(BASE), minister, null).andExpect(status().isForbidden());
        request(delete("/api/user/delete").param("ids", String.valueOf(STUDENT_USER_ID)), root, null)
                .andExpect(status().isForbidden());
        request(put(TARGET), root, Map.of("role", 3, "dept", "硬件部", "enabled", true))
                .andExpect(jsonPath("$.code").value(0));
        revoked(minister);
        request(get("/api/admin/me"), bearer(STUDENT_USER_ID, NEW), null)
                .andExpect(jsonPath("$.data.dept").value("硬件部"));
    }

    @Test
    void simultaneousRemovalsPreserveOneSuperAdmin() throws Exception {
        String first = setupRoot();
        insertDefaultStudent();
        request(post(BASE), first, Map.of("role", 1, "id", STUDENT_USER_ID, "password", NEW))
                .andExpect(jsonPath("$.code").value(0));
        String second = bearer(STUDENT_USER_ID, NEW);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> {
                start.await();
                return request(delete(TARGET), first, null).andReturn().getResponse().getStatus();
            });
            var b = executor.submit(() -> {
                start.await();
                return request(delete(BASE + "/" + ROOT), second, null).andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(java.util.List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 401);
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM admin_account WHERE enabled AND role=1",
                Integer.class)).isOne();
    }
}
