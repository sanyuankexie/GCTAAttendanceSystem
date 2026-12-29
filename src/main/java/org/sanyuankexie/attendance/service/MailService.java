package org.sanyuankexie.attendance.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.util.ByteArrayDataSource;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.mapper.UserMapper;
import org.sanyuankexie.attendance.model.AttachmentData;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.model.User;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.io.UnsupportedEncodingException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

@Service
@Slf4j
public class MailService {

    private static final String DEFAULT_MAIL_SENDER = "official@kexie.space";
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.of("Asia/Shanghai"));

    private final JavaMailSender javaMailSender;
    private final UserMapper userMapper;
    private final TemplateEngine templateEngine;
    private final SystemInfo systemInfo;

    public MailService(
            JavaMailSender javaMailSender,
            UserMapper userMapper,
            TemplateEngine templateEngine,
            SystemInfo systemInfo
    ) {
        this.javaMailSender = javaMailSender;
        this.userMapper = userMapper;
        this.templateEngine = templateEngine;
        this.systemInfo = systemInfo;
    }

    public void sendMailByUserId(Long userId, String mailTemplateName, String title, AttachmentData attachmentData) {
        if (userId == null) {
            return;
        }
        // The recipient may have lost access while the weekly report was queued.
        User user = attachmentData == null ? userMapper.selectByUserId(userId)
                : userMapper.selectWeeklyReportRecipient(userId);
        if (attachmentData != null && user == null) {
            log.warn("周报接收人 {} 缺少成员资料或全局管理权限，已跳过发送", userId);
            return;
        }
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
            return;
        }

        String toMail = user.getEmail().trim();
        if (!EMAIL_PATTERN.matcher(toMail).matches()) {
            log.warn("用户<{}>邮箱格式无效，跳过发送邮件", userId);
            return;
        }

        Context context = new Context();
        context.setVariable("userId", user.getId());
        context.setVariable("userName", user.getName());
        context.setVariable("nowDate", DATE_FORMATTER.format(Instant.now()));

        String sender = (systemInfo.getMailSender() != null && !systemInfo.getMailSender().isBlank())
                ? systemInfo.getMailSender().trim()
                : DEFAULT_MAIL_SENDER;

        try {
            MimeMessage mimeMessage = javaMailSender.createMimeMessage();
            MimeMessageHelper messageHelper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
            messageHelper.setFrom(sender, "科协官方");
            messageHelper.setTo(toMail);
            messageHelper.setSubject(title);

            String mailContent = templateEngine.process(mailTemplateName, context);
            messageHelper.setText(mailContent, true);
            if (attachmentData != null && attachmentData.getStream() != null) {
                messageHelper.addAttachment(
                        attachmentData.getFilename(),
                        new ByteArrayDataSource(
                                attachmentData.getStream().toByteArray(),
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                        )
                );
            }
            javaMailSender.send(messageHelper.getMimeMessage());
        } catch (MessagingException | UnsupportedEncodingException e) {
            log.error("发送<{}>的邮件失败", userId, e);
        }
    }
}
