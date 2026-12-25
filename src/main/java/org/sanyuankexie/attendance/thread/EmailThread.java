package org.sanyuankexie.attendance.thread;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.model.AttachmentData;
import org.sanyuankexie.attendance.service.MailService;

@AllArgsConstructor
@Slf4j
public class EmailThread implements Runnable {
    private MailService mailService;
    private Long userId;
    private String mailTemplateName;
    private String titleName;
    private AttachmentData attachmentData;

    @Override
    public void run() {
        try {
            mailService.sendMailByUserId(userId, mailTemplateName, titleName, attachmentData);
        } catch (Exception e) {
            log.error("Failed to send email template={} to userId={}", mailTemplateName, userId, e);
        }
    }
}
