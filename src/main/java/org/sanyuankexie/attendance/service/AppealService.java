package org.sanyuankexie.attendance.service;

import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.DTO.AppealDealDTO;
import org.sanyuankexie.attendance.common.DTO.AppealQueryDTO;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.common.helper.PageResultHelper;
import org.sanyuankexie.attendance.common.security.AdminAuthContext;
import org.sanyuankexie.attendance.mapper.AppealRecordMapper;
import org.sanyuankexie.attendance.mapper.AttendanceRecordMapper;
import org.sanyuankexie.attendance.mapper.UserMapper;
import org.sanyuankexie.attendance.model.AppealRecord;
import org.sanyuankexie.attendance.model.AppealRequest;
import org.sanyuankexie.attendance.model.AttendanceRecord;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.model.User;
import org.sanyuankexie.attendance.thread.EmailThread;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;

@Service
@Slf4j
public class AppealService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_PAGE_NUM = 10_000;

    private final SystemInfo systemInfo;
    private final AppealRecordMapper appealRecordMapper;
    private final AttendanceRecordMapper attendanceRecordMapper;
    private final UserMapper userMapper;
    private final UserService userService;
    private final AdminService adminService;
    private final MailService mailService;
    private final ThreadPoolTaskExecutor threadPoolTaskExecutor;

    public AppealService(
            SystemInfo systemInfo,
            AppealRecordMapper appealRecordMapper,
            AttendanceRecordMapper attendanceRecordMapper,
            UserMapper userMapper,
            UserService userService,
            AdminService adminService,
            MailService mailService,
            ThreadPoolTaskExecutor threadPoolTaskExecutor
    ) {
        this.systemInfo = systemInfo;
        this.appealRecordMapper = appealRecordMapper;
        this.attendanceRecordMapper = attendanceRecordMapper;
        this.userMapper = userMapper;
        this.userService = userService;
        this.adminService = adminService;
        this.mailService = mailService;
        this.threadPoolTaskExecutor = threadPoolTaskExecutor;
    }

    @Transactional
    public String uploadAppeal(AppealRequest appealRequest) {
        User requestUser = appealRequest.getAppealUser();
        if (requestUser == null || requestUser.getId() == null) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "申诉人不能为空");
        }
        User dbUser = userMapper.lockByUserId(requestUser.getId());
        if (dbUser == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, requestUser.getId());
        }

        UserService.parseAndValidateHours(appealRequest.getRequireAddTime(), false);
        String normalizedRequireAddTime = appealRequest.getRequireAddTime().trim();

        String rawSignRecordId = appealRequest.getSignRecordId();
        String signRecordId = (rawSignRecordId == null || rawSignRecordId.isBlank())
                ? null
                : rawSignRecordId.trim();
        String term = systemInfo.getTerm();
        if (signRecordId != null) {
            AttendanceRecord signRecord = attendanceRecordMapper.selectRecordById(signRecordId);
            if (signRecord == null) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "关联的签到记录不存在");
            }
            if (!dbUser.getId().equals(signRecord.getUserId())) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "不能申诉他人的签到记录");
            }
            if (!term.equals(signRecord.getTerm())) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "只能申诉当前学期的签到记录");
            }
            if (appealRecordMapper.countActiveBySignRecordId(signRecordId) > 0) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "该签到记录已存在待处理或已通过的申诉");
            }
        }

        long nowTime = System.currentTimeMillis();
        String thisRecordId = nowTime + "_" + dbUser.getId() + "_" + UUID.randomUUID().toString().substring(0, 8);

        AppealRecord appealRecord = new AppealRecord();
        appealRecord.setId(thisRecordId);
        appealRecord.setSignRecordId(signRecordId);
        appealRecord.setAppealUser(dbUser);
        appealRecord.setRequireAddTime(normalizedRequireAddTime);
        appealRecord.setReason(appealRequest.getReason());
        appealRecord.setAppealImageUrls(appealRequest.getAppealImageUrls());
        appealRecord.setAppealTime(nowTime);
        appealRecord.setStatus(0);
        appealRecord.setTerm(term);

        appealRecordMapper.insert(appealRecord);
        runAfterCommit(() -> sendMailRemindManager(dbUser.getId()));
        return thisRecordId;
    }

    public void sendMailRemindManager(long studentId) {
        User user = userMapper.selectByUserId(studentId);
        if (user == null) {
            log.warn("发送申诉提醒失败: 找不到用户 {}", studentId);
            return;
        }
        List<User> managers = userMapper.selectDepartmentManagers(user.getDept());
        if (managers.isEmpty()) {
            managers = userMapper.selectPresidium();
        }
        for (User manager : managers) {
            Long target = manager.getId();
            try {
                threadPoolTaskExecutor.execute(
                        new EmailThread(mailService, target, "RemindManager.html", "[科协事务]: 有新的申诉需要处理", null)
                );
                log.info("<System><{}>已发送提醒成功", target);
            } catch (Exception e) {
                log.error("<System><{}>事务提醒发生了一些错误", target, e);
            }
        }
    }

    @Transactional(readOnly = true)
    public PageResultHelper<AppealRecord> getAppealList(AppealQueryDTO appealQueryDTO) {
        AppealQueryDTO query = appealQueryDTO != null ? appealQueryDTO : new AppealQueryDTO();
        String dept = query.getDepartment();
        if (dept == null || dept.isBlank()) {
            dept = AdminAuthContext.requireCurrent().dept();
        } else {
            AdminAuthContext.checkDepartment(dept);
        }
        int pageNum = (query.getPageNum() == null || query.getPageNum() < 1)
                ? 1
                : Math.min(query.getPageNum(), MAX_PAGE_NUM);
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1)
                ? DEFAULT_PAGE_SIZE
                : Math.min(query.getPageSize(), MAX_PAGE_SIZE);
        long offset = (long) (pageNum - 1) * pageSize;

        List<AppealRecord> records = appealRecordMapper.selectAppealRecords(
                query.getAppealId(),
                query.getName(),
                dept,
                query.getTerm(),
                query.getStudentId(),
                query.getStatus(),
                query.getOperator(),
                pageSize,
                offset
        );
        long total = appealRecordMapper.countAppealRecords(
                query.getAppealId(),
                query.getName(),
                dept,
                query.getTerm(),
                query.getStudentId(),
                query.getStatus(),
                query.getOperator()
        );
        return new PageResultHelper<>(records, total, pageNum, pageSize);
    }

    @Transactional
    public String dealAppeal(AppealDealDTO appealDealDTO) {
        long operatorId = AdminAuthContext.requireCurrentUserId();

        AppealRecord record = appealRecordMapper.lockById(appealDealDTO.getDealAppealId());
        if (record == null) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "未找到对应的申诉记录");
        }
        if (record.getAppealUser() == null || record.getAppealUser().getId() == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST);
        }

        AdminAuthContext.checkDepartment(record.getAppealUser().getDept());
        if (record.getStatus() != 0) {
            throw new ServiceException(CExceptionEnum.APPEAL_ALREADY_DEALT);
        }

        User operator = new User();
        operator.setId(operatorId);
        record.setOperator(operator);
        record.setDealTime(System.currentTimeMillis());

        boolean approved = Boolean.TRUE.equals(appealDealDTO.getResult());
        String addTime = null;
        if (approved) {
            if (!systemInfo.getTerm().equals(record.getTerm())) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "不能将其他学期的申诉时长计入本学期");
            }
            addTime = (appealDealDTO.getRealAddTime() == null || appealDealDTO.getRealAddTime().isBlank())
                    ? record.getRequireAddTime()
                    : appealDealDTO.getRealAddTime().trim();
            UserService.parseAndValidateHours(addTime, false);
            addTime = addTime.trim();
            record.setStatus(1);
            record.setRealAddTime(addTime);
            record.setFailedReason(null);
        } else {
            record.setStatus(2);
            record.setFailedReason(appealDealDTO.getFailedReason());
            record.setRealAddTime(null);
        }

        int updated = appealRecordMapper.dealAppealIfPending(record);
        if (updated == 0) {
            throw new ServiceException(CExceptionEnum.APPEAL_ALREADY_DEALT);
        }

        Long appealUserId = record.getAppealUser().getId();
        if (approved) {
            userService.modifyTimeInternal("add", appealUserId, addTime, null, operatorId);
        }

        adminService.audit(approved ? "通过申诉" : "驳回申诉", record.getId());
        runAfterCommit(() -> sendMailRemindAppealer(appealUserId));
        return "处理成功";
    }

    public void sendMailRemindAppealer(long studentId) {
        try {
            threadPoolTaskExecutor.execute(
                    new EmailThread(mailService, studentId, "RemindAppealer.html", "[科协事务]: 你的申诉已被处理", null)
            );
            log.info("<System><{}>已发送提醒成功", studentId);
        } catch (Exception e) {
            log.error("<System><{}>事务提醒发生了一些错误", studentId, e);
        }
    }

    private void runAfterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    executeAfterCommitSafely(task);
                }
            });
        } else {
            executeAfterCommitSafely(task);
        }
    }

    private void executeAfterCommitSafely(Runnable task) {
        try {
            task.run();
        } catch (Exception e) {
            log.error("事务提交后异步任务执行失败", e);
        }
    }
}
