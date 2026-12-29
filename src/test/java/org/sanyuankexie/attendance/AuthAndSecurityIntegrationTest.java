package org.sanyuankexie.attendance;

import io.minio.MinioClient;
import io.minio.StatObjectArgs;
import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.service.MinioService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.sanyuankexie.attendance.common.security.AdminPrincipal;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthAndSecurityIntegrationTest extends AbstractIntegrationTest {

    @Test
    void imageUploadReturnsPublicUrlWithoutAdminToken(@Autowired MinioService storage) throws Exception {
        MinioClient client = mock(MinioClient.class);
        when(client.statObject(any(StatObjectArgs.class))).thenThrow(new java.io.IOException("not found"));
        Object original = ReflectionTestUtils.getField(storage, "minioClient");
        ReflectionTestUtils.setField(storage, "minioClient", client);
        try {
            var image = new MockMultipartFile("images", "proof.jpg", "image/jpeg",
                    new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0});
            mockMvc.perform(multipart("/api/appeal/uploadImage").file(image))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data[0]").value(org.hamcrest.Matchers.startsWith(
                            "https://cdn.test.local/data/test-bucket/")));
        } finally {
            ReflectionTestUtils.setField(storage, "minioClient", original);
        }
    }

    @Test
    void loginSucceedsForAdminAndReturnsValidJwt() throws Exception {
        insertDefaultAdmin();

        String body = objectMapper.writeValueAsString(Map.of(
                "id", ADMIN_USER_ID,
                "password", TEST_ADMIN_PASSWORD
        ));

        MvcResult result = mockMvc.perform(post("/api/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").isString())
                .andReturn();

        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").asText();
        Optional<AdminPrincipal> principal = jwtTokenService.parseToken(token);
        assertThat(principal).isPresent();
        assertThat(principal.get().userId()).isEqualTo(ADMIN_USER_ID);
        assertThat(principal.get().role()).isEqualTo(2);
    }

    @Test
    void loginRejectsNonAdminWrongPasswordUnknownUserAndMissingFields() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();

        // Non-admin user (role == 0)
        mockMvc.perform(post("/api/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "id", STUDENT_USER_ID,
                                "password", TEST_ADMIN_PASSWORD
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-100));

        // Wrong password
        mockMvc.perform(post("/api/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "id", ADMIN_USER_ID,
                                "password", "wrong-password"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-100));

        // Unknown user
        mockMvc.perform(post("/api/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "id", 2099999999L,
                                "password", TEST_ADMIN_PASSWORD
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-100));

        // Missing password
        mockMvc.perform(post("/api/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":2022000001}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(-400));

        // Missing id
        mockMvc.perform(post("/api/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"test-admin-password\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(-400));
    }

    @Test
    void allAdminEndpointsReturn401WithoutValidAdminToken() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();

        String tamperedToken = "Bearer " + jwtTokenService.generateToken(new AdminPrincipal(ADMIN_USER_ID, 2, null, "test-session")) + "tampered";
        String studentToken = studentBearerHeader();

        List<Supplier<MockHttpServletRequestBuilder>> adminEndpoints = List.of(
                () -> get("/api/appeal/getAppeal"),
                () -> post("/api/appeal/dealAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dealAppealId\":\"x\",\"result\":true}"),
                () -> post("/api/user/modify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operation\":\"add\",\"userId\":2023000001,\"time\":\"1\"}"),
                () -> multipart("/api/user/import")
                        .file(new MockMultipartFile("user", "users.xlsx", "application/octet-stream", new byte[]{1})),
                () -> post("/api/user/addSingleUser")
                        .param("id", "2023000099")
                        .param("name", "Test")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "a@kexie.space")
                        .param("learn", "Java"),
                () -> delete("/api/user/delete").param("ids", "2023000001"),
                () -> get("/api/user/export"),
                () -> get("/api/record/export").param("term", TEST_TERM).param("week", "1"),
                () -> get("/api/record/export/term")
                        .param("term", TEST_TERM)
                        .param("start_week", "1")
                        .param("end_week", "2")
        );

        for (Supplier<MockHttpServletRequestBuilder> endpoint : adminEndpoints) {
            // Missing Authorization header
            mockMvc.perform(endpoint.get())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(-401));

            // Fake/tampered Bearer token
            mockMvc.perform(endpoint.get().header("Authorization", tamperedToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(-401));

            // Valid signature but role == 0
            mockMvc.perform(endpoint.get().header("Authorization", studentToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(-401));
        }
    }

    @Test
    void allPublicStudentEndpointsWorkWithoutAdminToken() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertUser(2023000002L, "StudentTwo", "软件部", "5111", "s2@kexie.space", "s2", 23, "Java", 0);

        // signIn
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // online list
        mockMvc.perform(get("/api/record/online"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // online/{id}
        mockMvc.perform(get("/api/record/online/{id}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // time/{id}
        mockMvc.perform(get("/api/record/time/{id}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // topFive
        mockMvc.perform(get("/api/record/topFive"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // signOut
        mockMvc.perform(post("/api/user/signOut")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // record/{id}, record/{id}/{term}, record/term/{id}
        mockMvc.perform(get("/api/record/{id}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/record/{id}/{term}", STUDENT_USER_ID, TEST_TERM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/record/term/{id}", STUDENT_USER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // complaint (sign in second student first)
        mockMvc.perform(post("/api/user/signIn")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2023000002}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/user/complaint")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":2023000002,\"operatorUserId\":2023000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // uploadAppeal
        Map<String, Object> appealPayload = Map.of(
                "appealUser", Map.of(
                        "id", STUDENT_USER_ID,
                        "name", "StudentOne",
                        "dept", "软件部",
                        "location", "5111",
                        "email", "student1@kexie.space",
                        "learn", "后端开发"
                ),
                "requireAddTime", "1.0",
                "reason", "Forgot to sign out"
        );
        mockMvc.perform(post("/api/appeal/uploadAppeal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(appealPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void revokedDemotedOrDeletedAdminJwtIsRejectedWith401WithoutMutatingDb() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();

        // Issue a valid admin JWT via login
        MvcResult loginResult = mockMvc.perform(post("/api/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "id", ADMIN_USER_ID,
                                "password", TEST_ADMIN_PASSWORD
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        String demotedAdminBearer = "Bearer " + objectMapper.readTree(
                loginResult.getResponse().getContentAsString()
        ).get("data").asText();

        // Disable this account without changing the legacy member role.
        jdbcTemplate.update("UPDATE admin_account SET enabled = FALSE WHERE user_id = ?", ADMIN_USER_ID);

        String modifyPayload = objectMapper.writeValueAsString(Map.of(
                "operation", "add",
                "userId", STUDENT_USER_ID,
                "time", "1.0",
                "week", TEST_CURRENT_WEEK
        ));

        mockMvc.perform(post("/api/user/modify")
                        .header("Authorization", demotedAdminBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(modifyPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(-401));

        // Issue a valid JWT for a second admin, then delete that admin from DB
        long deletedAdminId = 2022000099L;
        insertUser(deletedAdminId, "TempAdmin", "软件部", "5111", "tempadmin@kexie.space", "ta", 22, "Java", 2);
        String deletedAdminBearer = ministerBearer(deletedAdminId, "软件部");
        jdbcTemplate.update("DELETE FROM admin_account WHERE user_id = ?", deletedAdminId);

        mockMvc.perform(post("/api/user/modify")
                        .header("Authorization", deletedAdminBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(modifyPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(-401));

        // Verify neither rejected request mutated attendance_rank or attendance_record
        Integer rankCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_rank", Integer.class);
        Integer recordCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attendance_record", Integer.class);
        assertThat(rankCount).isEqualTo(0);
        assertThat(recordCount).isEqualTo(0);
    }

    @Test
    void exceptionAdviceReturns404ForUnknownRouteAnd405ForUnsupportedMethod() throws Exception {
        mockMvc.perform(get("/api/nonexistent-route"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(-404));

        mockMvc.perform(delete("/api/user/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(-405));
    }
}
