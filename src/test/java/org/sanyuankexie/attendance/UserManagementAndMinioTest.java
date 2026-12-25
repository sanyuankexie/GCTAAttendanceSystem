package org.sanyuankexie.attendance;

import cn.idev.excel.FastExcel;
import com.opencsv.CSVReader;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.model.MinioConfig;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.model.User;
import org.sanyuankexie.attendance.service.MinioService;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserManagementAndMinioTest extends AbstractIntegrationTest {

    private static final byte[] VALID_PNG_BYTES = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D
    };
    private static final byte[] VALID_JPEG_BYTES = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
            0x00, 0x10, 0x4A, 0x46
    };

    @Test
    void unreadableWorkbookCannotReportSuccessfulImport() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getInputStream()).thenThrow(new java.io.IOException("read failed"));
        assertThatThrownBy(() -> userService.importUser(file))
                .isInstanceOf(ServiceException.class)
                .extracting("code").isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());
    }

    @Test
    void deletingAnOnlineStudentRollsBackTheWholeBatch() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();
        insertUser(2023000002L, "Other", "软件部", "5111", "other@test.com", null, 23, "Go", 0);
        userService.signIn(STUDENT_USER_ID);
        mockMvc.perform(delete("/api/user/delete")
                        .header("Authorization", adminBearerHeader())
                        .param("ids", STUDENT_USER_ID + ",2023000002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));
        assertThat(userService.getUserByUserId(STUDENT_USER_ID)).isNotNull();
        assertThat(userService.getUserByUserId(2023000002L)).isNotNull();
        userService.signOut(STUDENT_USER_ID);
    }

    @Test
    void addSingleUserRejectsInvalidFieldsWithoutInsertingAndAcceptsValidSpaceEmailAndUpdates() throws Exception {
        insertDefaultAdmin();

        // Invalid email
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000011")
                        .param("name", "BadEmail")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "not-an-email")
                        .param("grade", "23")
                        .param("learn", "Java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Invalid dept
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000012")
                        .param("name", "BadDept")
                        .param("dept", "未知部")
                        .param("location", "5111")
                        .param("email", "valid@kexie.space")
                        .param("grade", "23")
                        .param("learn", "Java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Invalid location
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000013")
                        .param("name", "BadLoc")
                        .param("dept", "软件部")
                        .param("location", "9999")
                        .param("email", "valid@kexie.space")
                        .param("grade", "23")
                        .param("learn", "Java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Invalid studentId length (not 10 digits)
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "12345")
                        .param("name", "ShortId")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "valid@kexie.space")
                        .param("grade", "23")
                        .param("learn", "Java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Blank learn
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000014")
                        .param("name", "BlankLearn")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "valid@kexie.space")
                        .param("grade", "23")
                        .param("learn", "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        // Non-numeric grade ("23级")
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000015")
                        .param("name", "BadGrade")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "valid@kexie.space")
                        .param("grade", "23级")
                        .param("learn", "Java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        Integer invalidInserted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user` WHERE id IN (2023000011, 2023000012, 2023000013, 2023000014, 2023000015, 12345)",
                Integer.class
        );
        assertThat(invalidInserted).isEqualTo(0);

        // Valid user with .space email inserts cleanly
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000020")
                        .param("name", "SpaceUser")
                        .param("dept", "安全部")
                        .param("location", "5111")
                        .param("email", "test@kexie.space")
                        .param("githubId", "space-gh")
                        .param("grade", "23")
                        .param("learn", "Web 安全"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.result").value("2023000020(SpaceUser): 已成功插入"));

        // Updating existing user persists changes
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000020")
                        .param("name", "SpaceUser")
                        .param("dept", "安全部")
                        .param("location", "5108")
                        .param("email", "test@kexie.space")
                        .param("githubId", "space-gh")
                        .param("grade", "23")
                        .param("learn", "PWN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.result").value(org.hamcrest.Matchers.containsString("更新了数据")));

        String updatedLocation = jdbcTemplate.queryForObject(
                "SELECT location FROM `user` WHERE id = 2023000020",
                String.class
        );
        assertThat(updatedLocation).isEqualTo("5108");
    }

    @Test
    void importExportCsvAndDeleteUsersWorkEndToEnd() throws Exception {
        insertDefaultAdmin();
        insertDefaultStudent();

        User newUser = new User();
        newUser.setId(2023000050L);
        newUser.setName("ImportedNew");
        newUser.setDept("硬件部");
        newUser.setLocation("5108");
        newUser.setEmail("imported.new@kexie.space");
        newUser.setGithubId("imp-gh");
        newUser.setGrade("23");
        newUser.setLearn("嵌入式");
        newUser.setRole(0);

        User updatedStudent = new User();
        updatedStudent.setId(STUDENT_USER_ID);
        updatedStudent.setName("StudentOneUpdated");
        updatedStudent.setDept("软件部");
        updatedStudent.setLocation("5111");
        updatedStudent.setEmail("student1@kexie.space");
        updatedStudent.setGithubId("stu1-gh");
        updatedStudent.setGrade("23");
        updatedStudent.setLearn("后端开发");
        updatedStudent.setRole(0);

        ByteArrayOutputStream excelOut = new ByteArrayOutputStream();
        FastExcel.write(excelOut, User.class).sheet("Users").doWrite(List.of(newUser, updatedStudent));
        MockMultipartFile uploadFile = new MockMultipartFile(
                "user",
                "users.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                excelOut.toByteArray()
        );

        mockMvc.perform(multipart("/api/user/import")
                        .file(uploadFile)
                        .header("Authorization", adminBearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.result").value("总共人数:2 修改人数:1 新增人数:1"));

        // Export CSV and verify headers matching AttendanceAdmin MemberList.vue
        MvcResult csvResult = mockMvc.perform(get("/api/user/export")
                        .header("Authorization", adminBearerHeader())
                        .param("grade", "23"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andReturn();

        try (CSVReader csvReader = new CSVReader(new StringReader(csvResult.getResponse().getContentAsString()))) {
            List<String[]> rows = csvReader.readAll();
            assertThat(rows.get(0)).containsExactly(
                    "ID", "Name", "Dept", "Location", "Email", "Github ID", "Grade", "Learn"
            );
            assertThat(rows).hasSize(3);
            assertThat(rows.stream().skip(1).map(r -> r[0]).toList())
                    .containsExactlyInAnyOrder(String.valueOf(STUDENT_USER_ID), "2023000050");
        }

        // Delete comma-separated user IDs
        mockMvc.perform(delete("/api/user/delete")
                        .header("Authorization", adminBearerHeader())
                        .param("ids", STUDENT_USER_ID + ", 2023000050"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.result").value("成功删除 2 名用户"));

        Integer remaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user` WHERE id IN (?, 2023000050)",
                Integer.class, STUDENT_USER_ID
        );
        assertThat(remaining).isEqualTo(0);
    }

    @Test
    void excelImportSkipsInvalidGradeAndBlankLearnRowsWithoutRollingBackValidRows() throws Exception {
        insertDefaultAdmin();

        User badGradeUser = new User();
        badGradeUser.setId(2023000061L);
        badGradeUser.setName("BadGradeRow");
        badGradeUser.setDept("软件部");
        badGradeUser.setLocation("5111");
        badGradeUser.setEmail("badgrade@kexie.space");
        badGradeUser.setGrade("23级");
        badGradeUser.setLearn("Java");
        badGradeUser.setRole(0);

        User blankLearnUser = new User();
        blankLearnUser.setId(2023000062L);
        blankLearnUser.setName("BlankLearnRow");
        blankLearnUser.setDept("软件部");
        blankLearnUser.setLocation("5111");
        blankLearnUser.setEmail("blanklearn@kexie.space");
        blankLearnUser.setGrade("23");
        blankLearnUser.setLearn("   ");
        blankLearnUser.setRole(0);

        User validUser = new User();
        validUser.setId(2023000063L);
        validUser.setName("ValidRow");
        validUser.setDept("安全部");
        validUser.setLocation("5111");
        validUser.setEmail("validrow@kexie.space");
        validUser.setGrade("23");
        validUser.setLearn("PWN");
        validUser.setRole(0);

        ByteArrayOutputStream excelOut = new ByteArrayOutputStream();
        FastExcel.write(excelOut, User.class).sheet("Users").doWrite(List.of(badGradeUser, blankLearnUser, validUser));
        MockMultipartFile uploadFile = new MockMultipartFile(
                "user",
                "mixed.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                excelOut.toByteArray()
        );

        mockMvc.perform(multipart("/api/user/import")
                        .file(uploadFile)
                        .header("Authorization", adminBearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.result").value("总共人数:3 修改人数:0 新增人数:1"))
                .andExpect(jsonPath("$.data.info.length()").value(2));

        Integer validInserted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user` WHERE id = 2023000063",
                Integer.class
        );
        Integer invalidInserted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user` WHERE id IN (2023000061, 2023000062)",
                Integer.class
        );
        assertThat(validInserted).isEqualTo(1);
        assertThat(invalidInserted).isEqualTo(0);
    }

    @Test
    void minioServiceSanitizesPathTraversalAndRejectsOversizedAndNonImageFiles() throws Exception {
        MinioConfig minioConfig = new MinioConfig();
        minioConfig.setEndPoint("");
        minioConfig.setBucketName("test-bucket");

        SystemInfo systemInfo = new SystemInfo();
        systemInfo.setMinioPublicUrl("https://cdn.test.local/data/");

        MinioService minioService = new MinioService(minioConfig, systemInfo);
        MinioClient mockClient = mock(MinioClient.class);
        when(mockClient.statObject(any(StatObjectArgs.class))).thenThrow(new RuntimeException("not found"));
        ReflectionTestUtils.setField(minioService, "minioClient", mockClient);

        // Path-traversal filename must be sanitized to <UUID>.png
        MockMultipartFile traversalPng = new MockMultipartFile(
                "images",
                "../../evil.png",
                MinioService.MIME_PNG,
                VALID_PNG_BYTES
        );
        MockMultipartFile validJpeg = new MockMultipartFile(
                "images",
                "proof.jpg",
                MinioService.MIME_JPEG,
                VALID_JPEG_BYTES
        );

        List<String> urls = minioService.uploadImages(new MultipartFile[]{traversalPng, validJpeg});
        assertThat(urls).hasSize(2);

        ArgumentCaptor<PutObjectArgs> putCaptor = ArgumentCaptor.forClass(PutObjectArgs.class);
        verify(mockClient, times(2)).putObject(putCaptor.capture());
        String storedPngName = putCaptor.getAllValues().get(0).object();
        String storedJpegName = putCaptor.getAllValues().get(1).object();
        assertThat(storedPngName).doesNotContain("..").doesNotContain("/").doesNotContain("\\");
        assertThat(storedPngName).matches("^[0-9a-f-]{36}\\.png$");
        assertThat(urls.get(0)).isEqualTo("https://cdn.test.local/data/test-bucket/" + storedPngName);
        assertThat(storedJpegName).matches("^[0-9a-f-]{36}\\.jpg$");
        assertThat(urls.get(1)).isEqualTo("https://cdn.test.local/data/test-bucket/" + storedJpegName);

        // Oversized (>5MB) file rejected
        byte[] oversized = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(VALID_JPEG_BYTES, 0, oversized, 0, VALID_JPEG_BYTES.length);
        MockMultipartFile tooBigFile = new MockMultipartFile("images", "huge.jpg", MinioService.MIME_JPEG, oversized);
        assertThatThrownBy(() -> minioService.uploadImages(new MultipartFile[]{tooBigFile}))
                .isInstanceOf(ServiceException.class)
                .extracting("code")
                .isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());

        assertThatThrownBy(() -> minioService.upload("huge.jpg",
                new ByteArrayInputStream(oversized), MinioService.MIME_JPEG))
                .isInstanceOf(ServiceException.class)
                .extracting("code").isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());
        verify(mockClient, times(2)).putObject(any(PutObjectArgs.class));

        // Non-image extension rejected
        MockMultipartFile txtFile = new MockMultipartFile("images", "shell.txt", MinioService.MIME_PNG, VALID_PNG_BYTES);
        assertThatThrownBy(() -> minioService.uploadImages(new MultipartFile[]{txtFile}))
                .isInstanceOf(ServiceException.class)
                .extracting("code")
                .isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());

        // Non-image MIME type rejected
        MockMultipartFile badMimeFile = new MockMultipartFile("images", "fake.png", "text/plain", VALID_PNG_BYTES);
        assertThatThrownBy(() -> minioService.uploadImages(new MultipartFile[]{badMimeFile}))
                .isInstanceOf(ServiceException.class)
                .extracting("code")
                .isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());

        // Direct upload rejects path traversal object name
        assertThatThrownBy(() -> minioService.upload(
                "../../evil.png",
                new ByteArrayInputStream(VALID_PNG_BYTES),
                VALID_PNG_BYTES.length,
                MinioService.MIME_PNG
        ))
                .isInstanceOf(ServiceException.class)
                .extracting("code")
                .isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());

        verify(mockClient, never()).removeObject(any());
    }

    @Test
    void privilegeEscalationAndNegativeStudentIdAreBlockedInAddSingleUserAndExcelImport() throws Exception {
        insertDefaultAdmin();
        long existingRoleOneAdmin = 2022000055L;
        insertUser(existingRoleOneAdmin, "RoleOneAdmin", "软件部", "5111", "r1@kexie.space", "r1-gh", 22, "Java", 1);

        // Negative 10-char student ID ("-123456789") rejected with -400 and 0 DB inserts
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "-123456789")
                        .param("name", "NegativeId")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "neg@kexie.space")
                        .param("grade", "23")
                        .param("learn", "Java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(-400));

        Integer negativeCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user` WHERE id = -123456789",
                Integer.class
        );
        assertThat(negativeCount).isEqualTo(0);

        // addSingleUser: new user submitting role=1 must be inserted with role=0
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", "2023000081")
                        .param("name", "AttemptAdmin")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "att1@kexie.space")
                        .param("grade", "23")
                        .param("learn", "Java")
                        .param("role", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        Integer newUserRole = jdbcTemplate.queryForObject(
                "SELECT role FROM `user` WHERE id = 2023000081",
                Integer.class
        );
        assertThat(newUserRole).isEqualTo(0);

        // addSingleUser: updating existing admin (role=1) with role=0 or role=5 preserves role=1
        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", String.valueOf(existingRoleOneAdmin))
                        .param("name", "RoleOneAdmin")
                        .param("dept", "软件部")
                        .param("location", "5111")
                        .param("email", "r1@kexie.space")
                        .param("grade", "22")
                        .param("learn", "Go")
                        .param("role", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        Integer roleAfterZeroUpdate = jdbcTemplate.queryForObject(
                "SELECT role FROM `user` WHERE id = ?",
                Integer.class, existingRoleOneAdmin
        );
        assertThat(roleAfterZeroUpdate).isEqualTo(1);

        mockMvc.perform(post("/api/user/addSingleUser")
                        .header("Authorization", adminBearerHeader())
                        .param("id", String.valueOf(existingRoleOneAdmin))
                        .param("name", "RoleOneAdmin")
                        .param("dept", "软件部")
                        .param("location", "5108")
                        .param("email", "r1@kexie.space")
                        .param("grade", "22")
                        .param("learn", "Go")
                        .param("role", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        Integer roleAfterFiveUpdate = jdbcTemplate.queryForObject(
                "SELECT role FROM `user` WHERE id = ?",
                Integer.class, existingRoleOneAdmin
        );
        String updatedLocation = jdbcTemplate.queryForObject(
                "SELECT location FROM `user` WHERE id = ?",
                String.class, existingRoleOneAdmin
        );
        assertThat(roleAfterFiveUpdate).isEqualTo(1);
        assertThat(updatedLocation).isEqualTo("5108");

        // Excel import: new user with role=1 -> role=0; existing admin (role=1) with role=0/5 -> stays role=1;
        // negative 10-char ID rejected
        User excelNewAdminAttempt = new User();
        excelNewAdminAttempt.setId(2023000082L);
        excelNewAdminAttempt.setName("ExcelNewAttempt");
        excelNewAdminAttempt.setDept("软件部");
        excelNewAdminAttempt.setLocation("5111");
        excelNewAdminAttempt.setEmail("excelnew@kexie.space");
        excelNewAdminAttempt.setGrade("23");
        excelNewAdminAttempt.setLearn("Java");
        excelNewAdminAttempt.setRole(1);

        User excelExistingAdminRoleZero = new User();
        excelExistingAdminRoleZero.setId(existingRoleOneAdmin);
        excelExistingAdminRoleZero.setName("RoleOneAdmin");
        excelExistingAdminRoleZero.setDept("软件部");
        excelExistingAdminRoleZero.setLocation("5108");
        excelExistingAdminRoleZero.setEmail("r1@kexie.space");
        excelExistingAdminRoleZero.setGrade("22");
        excelExistingAdminRoleZero.setLearn("Rust");
        excelExistingAdminRoleZero.setRole(0);

        User excelExistingAdminRoleFive = new User();
        excelExistingAdminRoleFive.setId(existingRoleOneAdmin);
        excelExistingAdminRoleFive.setName("RoleOneAdmin");
        excelExistingAdminRoleFive.setDept("软件部");
        excelExistingAdminRoleFive.setLocation("5111");
        excelExistingAdminRoleFive.setEmail("r1@kexie.space");
        excelExistingAdminRoleFive.setGrade("22");
        excelExistingAdminRoleFive.setLearn("Rust");
        excelExistingAdminRoleFive.setRole(5);

        User excelNegativeId = new User();
        excelNegativeId.setId(-123456789L);
        excelNegativeId.setName("ExcelNeg");
        excelNegativeId.setDept("软件部");
        excelNegativeId.setLocation("5111");
        excelNegativeId.setEmail("excelneg@kexie.space");
        excelNegativeId.setGrade("23");
        excelNegativeId.setLearn("Java");
        excelNegativeId.setRole(0);

        ByteArrayOutputStream excelOut = new ByteArrayOutputStream();
        FastExcel.write(excelOut, User.class).sheet("Users").doWrite(List.of(
                excelNewAdminAttempt,
                excelExistingAdminRoleZero,
                excelExistingAdminRoleFive,
                excelNegativeId
        ));
        MockMultipartFile uploadFile = new MockMultipartFile(
                "user",
                "privilege.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                excelOut.toByteArray()
        );

        mockMvc.perform(multipart("/api/user/import")
                        .file(uploadFile)
                        .header("Authorization", adminBearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        Integer excelInsertedRole = jdbcTemplate.queryForObject(
                "SELECT role FROM `user` WHERE id = 2023000082",
                Integer.class
        );
        Integer existingAdminRoleAfterImport = jdbcTemplate.queryForObject(
                "SELECT role FROM `user` WHERE id = ?",
                Integer.class, existingRoleOneAdmin
        );
        String existingAdminLearnAfterImport = jdbcTemplate.queryForObject(
                "SELECT learn FROM `user` WHERE id = ?",
                String.class, existingRoleOneAdmin
        );
        Integer negativeCountAfterImport = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user` WHERE id = -123456789",
                Integer.class
        );

        assertThat(excelInsertedRole).isEqualTo(0);
        assertThat(existingAdminRoleAfterImport).isEqualTo(1);
        assertThat(existingAdminLearnAfterImport).isEqualTo("Rust");
        assertThat(negativeCountAfterImport).isEqualTo(0);
    }

    @Test
    void csvExportNeutralizesFormulaInjectionCells() throws Exception {
        insertDefaultAdmin();
        insertUser(2023000091L, "=SUM(1,2)", "软件部", "5111", "f1@kexie.space", "gh1", 23, "Java", 0);
        insertUser(2023000092L, "+cmd", "软件部", "5111", "f2@kexie.space", "gh2", 23, "Go", 0);
        insertUser(2023000093L, "  =1+1", "软件部", "5111", "f3@kexie.space", "gh3", 23, "Go", 0);
        insertUser(2023000094L, "\n@cmd", "软件部", "5111", "f4@kexie.space", "gh4", 23, "Go", 0);

        MvcResult csvResult = mockMvc.perform(get("/api/user/export")
                        .header("Authorization", adminBearerHeader())
                        .param("grade", "23"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andReturn();

        try (CSVReader csvReader = new CSVReader(new StringReader(csvResult.getResponse().getContentAsString()))) {
            List<String[]> rows = csvReader.readAll();
            assertThat(rows).hasSize(5);
            List<String> exportedNames = rows.stream().skip(1).map(r -> r[1]).toList();
            assertThat(exportedNames).containsExactlyInAnyOrder("'=SUM(1,2)", "'+cmd", "'  =1+1", "'\n@cmd");
        }
    }

    @Test
    void minioServiceRejectsInvalidMagicBytesAndRollsBackPartialBatchUpload() throws Exception {
        MinioConfig minioConfig = new MinioConfig();
        minioConfig.setEndPoint("");
        minioConfig.setBucketName("test-bucket");

        SystemInfo systemInfo = new SystemInfo();
        systemInfo.setMinioPublicUrl("https://cdn.test.local/data/");

        MinioService minioService = new MinioService(minioConfig, systemInfo);
        MinioClient mockClient = mock(MinioClient.class);
        when(mockClient.statObject(any(StatObjectArgs.class))).thenThrow(new RuntimeException("not found"));
        ReflectionTestUtils.setField(minioService, "minioClient", mockClient);

        // 4-byte truncated PNG header must be rejected with 0 putObject calls
        MockMultipartFile truncatedPng = new MockMultipartFile(
                "images",
                "short.png",
                MinioService.MIME_PNG,
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47}
        );
        assertThatThrownBy(() -> minioService.uploadImages(new MultipartFile[]{truncatedPng}))
                .isInstanceOf(ServiceException.class)
                .extracting("code")
                .isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());

        // Plain text renamed .png must be rejected with 0 putObject calls
        MockMultipartFile textAsPng = new MockMultipartFile(
                "images",
                "plain.png",
                MinioService.MIME_PNG,
                "not a real png image".getBytes()
        );
        assertThatThrownBy(() -> minioService.uploadImages(new MultipartFile[]{textAsPng}))
                .isInstanceOf(ServiceException.class)
                .extracting("code")
                .isEqualTo(CExceptionEnum.INVALID_PARAM.getCode());

        verify(mockClient, never()).putObject(any(PutObjectArgs.class));

        // Multi-file batch where 2nd upload fails must clean up the 1st uploaded object via removeObject
        when(mockClient.putObject(any(PutObjectArgs.class)))
                .thenReturn(null)
                .thenThrow(new RuntimeException("MinIO disk full"));

        MockMultipartFile firstValidPng = new MockMultipartFile(
                "images", "first.png", MinioService.MIME_PNG, VALID_PNG_BYTES
        );
        MockMultipartFile secondValidJpeg = new MockMultipartFile(
                "images", "second.jpg", MinioService.MIME_JPEG, VALID_JPEG_BYTES
        );

        assertThatThrownBy(() -> minioService.uploadImages(new MultipartFile[]{firstValidPng, secondValidJpeg}))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("MinIO disk full");

        ArgumentCaptor<PutObjectArgs> putCaptor = ArgumentCaptor.forClass(PutObjectArgs.class);
        verify(mockClient, times(2)).putObject(putCaptor.capture());
        String firstUploadedObject = putCaptor.getAllValues().get(0).object();

        ArgumentCaptor<RemoveObjectArgs> removeCaptor = ArgumentCaptor.forClass(RemoveObjectArgs.class);
        verify(mockClient, times(1)).removeObject(removeCaptor.capture());
        assertThat(removeCaptor.getValue().bucket()).isEqualTo("test-bucket");
        assertThat(removeCaptor.getValue().object()).isEqualTo(firstUploadedObject);
    }
}
