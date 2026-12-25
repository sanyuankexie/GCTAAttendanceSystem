package org.sanyuankexie.attendance.common.job;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.DTO.RecordDTO;
import org.sanyuankexie.attendance.service.AttendanceRankService;
import org.sanyuankexie.attendance.service.MailService;
import org.sanyuankexie.attendance.service.UserService;
import org.sanyuankexie.attendance.thread.EmailThread;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@Slf4j
public class AutoSignOutJob {

    @Resource
    private UserService userService;

    @Resource
    private MailService mailService;

    @Resource
    private AttendanceRankService attendanceRankService;

    @Resource
    private ThreadPoolTaskExecutor threadPoolTaskExecutor;

    @Scheduled(cron = "0 30 23 ? * 1-4,7", zone = "Asia/Shanghai")
    void work() {
        executeInternal();
    }

    @Scheduled(cron = "0 0 0 ? * 6-7", zone = "Asia/Shanghai")
    void weekend() {
        executeInternal();
    }

    @Scheduled(cron = "0 29 23 ? * 1-4,7", zone = "Asia/Shanghai")
    void workingDayRemind() {
        executeRemind();
    }

    @Scheduled(cron = "0 59 23 ? * 5-6", zone = "Asia/Shanghai")
    void weekendRemind() {
        executeRemind();
    }

    public void executeRemind() {
        log.info("<System>开始发邮件提醒");

        List<RecordDTO> onlineUsers = attendanceRankService.getOnlineUserList();
        if (onlineUsers == null || onlineUsers.isEmpty()) {
            log.info("<System>当前无在线学生");
            return;
        }
        for (RecordDTO onlineUser : onlineUsers) {
            Long target = onlineUser.getUserId();
            try {
                threadPoolTaskExecutor.execute(new EmailThread(
                        mailService, target, "AutoSignOutRemind.html", "[科协签到]: 今日签退提醒", null));
            } catch (Exception e) {
                log.error("<System><{}>签退提醒发生了一些错误", target, e);
            }
        }
        log.info("<System>当前剩余人数:{}", attendanceRankService.getOnlineUserList().size());
    }

    public void executeInternal() {
        log.info("<System>开始自动签退");

        List<RecordDTO> onlineUsers = attendanceRankService.getOnlineUserList();
        if (onlineUsers == null || onlineUsers.isEmpty()) {
            log.info("<System>当前无在线学生");
            return;
        }
        for (RecordDTO onlineUser : onlineUsers) {
            Long target = onlineUser.getUserId();
            try {
                if (userService.helpSignOut(target)) {
                    threadPoolTaskExecutor.execute(new EmailThread(
                            mailService, target, "AutoSignOut.html", "[科协签到]: 晚间签退通知", null));
                    log.info("<System><{}>已自动签退", target);
                }
            } catch (Exception e) {
                log.error("<System><{}>自动签退时发生了一些错误", target, e);
            }
        }
        log.info("<System>当前剩余人数:{}", attendanceRankService.getOnlineUserList().size());
    }
}
