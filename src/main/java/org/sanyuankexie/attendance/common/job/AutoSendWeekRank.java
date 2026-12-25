package org.sanyuankexie.attendance.common.job;

import jakarta.annotation.Resource;
import jakarta.mail.internet.MimeUtility;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.helper.TimeHelper;
import org.sanyuankexie.attendance.model.AttachmentData;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.service.AttendanceRankService;
import org.sanyuankexie.attendance.service.MailService;
import org.sanyuankexie.attendance.thread.EmailThread;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

@Service
@Slf4j
public class AutoSendWeekRank {

    @Resource
    @Lazy
    private MailService mailService;

    @Resource
    private AttendanceRankService attendanceRankService;

    @Resource
    private ThreadPoolTaskExecutor threadPoolTaskExecutor;

    @Resource
    private TimeHelper timeHelper;

    @Resource
    private SystemInfo systemInfo;

    @Scheduled(cron = "0 0 8 ? * MON", zone = "Asia/Shanghai")
    void weeklySendRank() {
        try {
            scheduleSendMail();
        } catch (Exception e) {
            log.error("<System>每周打卡排名定时发送任务执行失败", e);
        }
    }

    public void scheduleSendMail() throws IOException {
        int nowWeek = timeHelper.getNowWeek();
        if (nowWeek <= 1) {
            log.info("<System>当前周序为 {}，跳过上周打卡排名发送", nowWeek);
            return;
        }
        Long target = systemInfo.getMailTarget();
        if (target == null) {
            log.warn("<System>未配置 attendance.mail-target，跳过每周打卡排名发送");
            return;
        }

        String term = systemInfo.getTerm();
        String label = formatTermLabel(term);
        int targetWeek = nowWeek - 1;
        ByteArrayOutputStream stream = attendanceRankService.generateLastWeekRankExcelBytes(term, targetWeek);
        if (stream == null) {
            log.error("周报生成失败，取消发送");
            return;
        }
        String fileName = label + "第" + targetWeek + "周.xlsx";
        String encodedFileName = MimeUtility.encodeText(fileName, "UTF-8", "B");

        AttachmentData attachmentData = new AttachmentData();
        attachmentData.setFilename(encodedFileName);
        attachmentData.setStream(stream);
        try {
            threadPoolTaskExecutor.execute(new EmailThread(
                    mailService, target, "AutoSendRank.html", "[科协通知]: 每周打卡统计", attachmentData));
            log.info("<System><{}>已提交每周报表发送任务", target);
        } catch (Exception e) {
            log.error("<System>发送每周打卡排名失败", e);
        }
    }

    private String formatTermLabel(String term) {
        if (term == null || term.isBlank()) {
            return "未知学期";
        }
        String[] parts = term.split("_");
        if (parts.length < 3) {
            return term;
        }
        return parts[0] + "-" + parts[1] + ("1".equals(parts[2]) ? "上学期" : "下学期");
    }
}
