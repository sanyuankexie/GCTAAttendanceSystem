package org.sanyuankexie.attendance;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.model.AttachmentData;
import org.sanyuankexie.attendance.service.MailService;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayOutputStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WeeklyReportAccessTest extends AbstractIntegrationTest {
    @Autowired MailService mail;

    @Test
    void reportsRequireCurrentGlobalAccessAtSendTime() {
        insertDefaultStudent();
        var report = new AttachmentData();
        report.setFilename("report.xlsx");
        report.setStream(new ByteArrayOutputStream());
        send(report);
        insertAccount(STUDENT_USER_ID, 3, "软件部");
        send(report);
        jdbcTemplate.update("UPDATE admin_account SET role=1, dept=NULL, enabled=FALSE");
        send(report);
        verify(javaMailSender, never()).send(any(MimeMessage.class));

        jdbcTemplate.update("UPDATE admin_account SET enabled=TRUE");
        send(report);
        jdbcTemplate.update("UPDATE admin_account SET role=2");
        send(report);
        jdbcTemplate.update("DELETE FROM admin_account");
        send(report);
        verify(javaMailSender, times(2)).send(any(MimeMessage.class));
    }

    private void send(AttachmentData report) {
        mail.sendMailByUserId(STUDENT_USER_ID, "AutoSendRank.html", "周报", report);
    }
}
