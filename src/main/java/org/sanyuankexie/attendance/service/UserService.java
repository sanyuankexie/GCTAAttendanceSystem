package org.sanyuankexie.attendance.service;

import cn.idev.excel.FastExcel;
import cn.idev.excel.context.AnalysisContext;
import cn.idev.excel.read.listener.ReadListener;
import com.opencsv.CSVWriter;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.DTO.RankDTO;
import org.sanyuankexie.attendance.common.DTO.UserStatusEnum;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.common.helper.TimeHelper;
import org.sanyuankexie.attendance.common.security.AdminAuthContext;
import org.sanyuankexie.attendance.mapper.AttendanceRankMapper;
import org.sanyuankexie.attendance.mapper.AttendanceRecordMapper;
import org.sanyuankexie.attendance.mapper.UserInsertMapper;
import org.sanyuankexie.attendance.mapper.UserMapper;
import org.sanyuankexie.attendance.model.AttendanceRank;
import org.sanyuankexie.attendance.model.AttendanceRecord;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.model.User;
import org.sanyuankexie.attendance.thread.EmailThread;
import org.springframework.beans.BeanUtils;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

@Service
@Slf4j
public class UserService {

    private static final long DEFEND_WINDOW_MS = 15_000L;
    private static final int DEFENDER_CLEANUP_THRESHOLD = 512;
    private static final long MIN_STUDENT_ID = 1_000_000_000L;
    private static final long MAX_STUDENT_ID = 9_999_999_999L;
    private static final long SYSTEM_OPERATOR_ID = 5201314L;
    private static final BigDecimal MILLIS_PER_HOUR = BigDecimal.valueOf(3_600_000L);
    private static final BigDecimal MAX_HOURS_PER_WEEK = BigDecimal.valueOf(168);
    private static final int MIN_WEEK = 1;
    private static final int MAX_WEEK = 53;
    private static final Pattern HOURS_PATTERN = Pattern.compile("^\\d{1,3}(\\.\\d{1,2})?$");
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern GRADE_PATTERN = Pattern.compile("^\\d{1,4}$");
    private static final Set<String> VALID_LOCATIONS = Set.of("5109", "5111", "5108");
    private static final Set<String> VALID_DEPTS = Set.of("多媒体部", "软件部", "硬件部", "安全部", "老人");
    private static final AtomicLong RECORD_ID_SEQ = new AtomicLong(0);

    private final ConcurrentHashMap<Long, Long> defenderMap = new ConcurrentHashMap<>();
    private final Object[] userLocks = new Object[256];

    private final TimeHelper timeHelper;
    private final SystemInfo systemInfo;
    private final ThreadPoolTaskExecutor threadPoolTaskExecutor;
    private final MailService mailService;
    private final AttendanceRankMapper rankMapper;
    private final AttendanceRankService rankService;
    private final AttendanceRecordService recordService;
    private final AttendanceRecordMapper recordMapper;
    private final UserMapper userMapper;
    private final UserInsertMapper insertMapper;
    private final AdminService adminService;
    private final TransactionTemplate transactionTemplate;

    public UserService(
            TimeHelper timeHelper,
            SystemInfo systemInfo,
            ThreadPoolTaskExecutor threadPoolTaskExecutor,
            MailService mailService,
            AttendanceRankMapper rankMapper,
            AttendanceRankService rankService,
            AttendanceRecordService recordService,
            AttendanceRecordMapper recordMapper,
            UserMapper userMapper,
            UserInsertMapper insertMapper,
            AdminService adminService,
            TransactionTemplate transactionTemplate
    ) {
        this.timeHelper = timeHelper;
        this.systemInfo = systemInfo;
        this.threadPoolTaskExecutor = threadPoolTaskExecutor;
        this.mailService = mailService;
        this.rankMapper = rankMapper;
        this.rankService = rankService;
        this.recordService = recordService;
        this.recordMapper = recordMapper;
        this.userMapper = userMapper;
        this.insertMapper = insertMapper;
        this.adminService = adminService;
        this.transactionTemplate = transactionTemplate;
        for (int i = 0; i < userLocks.length; i++) {
            userLocks[i] = new Object();
        }
    }

    public RankDTO signIn(Long userId) {
        long now = System.currentTimeMillis();
        if (timeHelper.noAllSign(now)) {
            throw new ServiceException(CExceptionEnum.No_ALLOW_TIME, userId);
        }
        if (timeHelper.noStart(now)) {
            throw new ServiceException(CExceptionEnum.TERM_NO_START, userId);
        }
        if (userId == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, (Long) null);
        }

        synchronized (lockFor(userId)) {
            return transactionTemplate.execute(txStatus -> {
                User user = userMapper.lockByUserId(userId);
                if (user == null) {
                    throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, userId);
                }

                AttendanceRecord onlineRecord = recordService.getOnlineRecordByUserId(userId);
                if (onlineRecord != null) {
                    throw new ServiceException(CExceptionEnum.USER_ONLINE, userId);
                }

                evictExpiredDefenders(now);
                Long lastTime = defenderMap.get(userId);
                if (lastTime != null && now - lastTime <= DEFEND_WINDOW_MS) {
                    throw new ServiceException(CExceptionEnum.FREQUENT_OPERATION, userId);
                }

                int nowWeek = timeHelper.getNowWeek();
                String term = systemInfo.getTerm();
                rankMapper.upsertAdd(userId, nowWeek, 0L, term);
                AttendanceRank rank = rankService.selectByUserIdAndWeek(userId, nowWeek);

                AttendanceRecord newRecord = new AttendanceRecord(
                        generateRecordId(now, userId),
                        userId,
                        now,
                        null,
                        UserStatusEnum.ONLINE.getStatus(),
                        userId,
                        term,
                        null
                );
                recordService.insert(newRecord);
                runAfterCommit(() -> defenderMap.put(userId, now));

                RankDTO rankDTO = new RankDTO();
                if (rank != null) {
                    BeanUtils.copyProperties(rank, rankDTO);
                }
                rankDTO.setUserName(user.getName());
                return rankDTO;
            });
        }
    }

    public RankDTO signOut(Long userId) {
        if (userId == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, (Long) null);
        }

        synchronized (lockFor(userId)) {
            return transactionTemplate.execute(txStatus -> {
                User user = getUserByUserId(userId);
                if (user == null) {
                    throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, userId);
                }

                AttendanceRecord onlineRecord = recordService.getOnlineRecordByUserId(userId);
                if (onlineRecord == null) {
                    throw new ServiceException(CExceptionEnum.USER_OFFLINE, userId);
                }

                long now = System.currentTimeMillis();
                Long start = onlineRecord.getStart();
                long duration = (start != null) ? Math.max(0L, now - start) : 0L;
                onlineRecord.setStatus(UserStatusEnum.OFFLINE.getStatus());
                onlineRecord.setEnd(now);
                int updated = recordMapper.updateOnlineRecordById(onlineRecord);
                if (updated != 1) {
                    throw new ServiceException(CExceptionEnum.USER_OFFLINE, userId);
                }

                int nowWeek = timeHelper.getNowWeek();
                String term = systemInfo.getTerm();
                rankMapper.upsertAdd(userId, nowWeek, duration, term);
                AttendanceRank rank = rankService.selectByUserIdAndWeek(userId, nowWeek);

                RankDTO rankDTO = new RankDTO();
                rankDTO.setAccumulatedTime(duration);
                if (rank != null) {
                    BeanUtils.copyProperties(rank, rankDTO);
                }
                rankDTO.setUserName(user.getName());
                return rankDTO;
            });
        }
    }

    public Void complaint(Long targetUserId, Long operatorUserId) {
        if (targetUserId == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, (Long) null);
        }
        if (operatorUserId == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, (Long) null);
        }

        synchronized (lockFor(targetUserId)) {
            return transactionTemplate.execute(txStatus -> {
                User user = getUserByUserId(targetUserId);
                if (user == null) {
                    throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, targetUserId);
                }

                AttendanceRecord onlineRecord = recordService.getOnlineRecordByUserId(targetUserId);
                if (onlineRecord == null) {
                    throw new ServiceException(CExceptionEnum.USER_C_OFFLINE, targetUserId);
                }
                if (userMapper.selectByUserId(operatorUserId) == null) {
                    throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, operatorUserId);
                }
                onlineRecord.setStatus(UserStatusEnum.FORCE_OFFLINE.getStatus());
                onlineRecord.setEnd(System.currentTimeMillis());
                onlineRecord.setOperatorId(operatorUserId);
                int updated = recordMapper.updateOnlineRecordById(onlineRecord);
                if (updated != 1) {
                    throw new ServiceException(CExceptionEnum.USER_C_OFFLINE, targetUserId);
                }
                runAfterCommit(() -> threadPoolTaskExecutor.execute(
                        new EmailThread(mailService, targetUserId, "complaint.html", "[科协签到]: 举报下线通知", null)
                ));
                return null;
            });
        }
    }

    public boolean helpSignOut(Long userId) {
        if (userId == null) {
            return false;
        }
        synchronized (lockFor(userId)) {
            Boolean signedOut = transactionTemplate.execute(txStatus -> {
                AttendanceRecord onlineRecord = recordService.getOnlineRecordByUserId(userId);
                if (onlineRecord == null) {
                    return false;
                }
                onlineRecord.setStatus(UserStatusEnum.FORCE_OFFLINE.getStatus());
                onlineRecord.setEnd(System.currentTimeMillis());
                onlineRecord.setOperatorId(SYSTEM_OPERATOR_ID);
                return recordMapper.updateOnlineRecordById(onlineRecord) == 1;
            });
            return Boolean.TRUE.equals(signedOut);
        }
    }

    public User getUserByUserId(Long userId) {
        if (userId == null) {
            return null;
        }
        return userMapper.selectByUserId(userId);
    }

    public static BigDecimal parseAndValidateHours(String rawTime, boolean allowZero) {
        if (rawTime == null || rawTime.isBlank()) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "时长不能为空");
        }
        String trimmed = rawTime.trim();
        if (!HOURS_PATTERN.matcher(trimmed).matches()) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "时长格式不合法");
        }
        BigDecimal hours;
        try {
            hours = new BigDecimal(trimmed);
        } catch (NumberFormatException e) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "时长格式不合法");
        }
        if (allowZero) {
            if (hours.compareTo(BigDecimal.ZERO) < 0 || hours.compareTo(MAX_HOURS_PER_WEEK) > 0) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "时长必须在 0 到 168 小时之间");
            }
        } else {
            if (hours.compareTo(BigDecimal.ZERO) <= 0 || hours.compareTo(MAX_HOURS_PER_WEEK) > 0) {
                throw new ServiceException(CExceptionEnum.INVALID_PARAM, "时长必须大于 0 且不超过 168 小时");
            }
        }
        return hours;
    }

    public RankDTO modifyTime(String operation, Long userId, String time, Integer week) {
        long operatorId = AdminAuthContext.requireCurrentUserId();
        return modifyTimeInternal(operation, userId, time, week, operatorId);
    }

    public RankDTO modifyTimeInternal(String operation, Long userId, String time, Integer week, Long operatorId) {
        if (userId == null || operation == null || operation.isBlank() || time == null || time.isBlank()) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM);
        }
        if (operatorId == null || operatorId != AdminAuthContext.requireCurrentUserId()) {
            throw new ServiceException(CExceptionEnum.UNAUTHORIZED);
        }
        if (!"add".equals(operation) && !"sub".equals(operation) && !"set".equals(operation)) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "不支持的操作类型: " + operation);
        }

        BigDecimal hours = parseAndValidateHours(time, "set".equals(operation));
        long millis = hours.multiply(MILLIS_PER_HOUR)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        int targetWeek = (week == null) ? timeHelper.getNowWeek() : week;
        if (targetWeek < MIN_WEEK || targetWeek > MAX_WEEK) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "周序必须在 1 到 53 之间");
        }

        return transactionTemplate.execute(txStatus -> {
            User user = userMapper.lockByUserId(userId);
            if (user == null) {
                throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, userId);
            }

            AdminAuthContext.checkDepartment(user.getDept());

            String term = systemInfo.getTerm();
            // 先确保排名行存在，再锁定读取最新余额，避免并发签退影响流水差额。
            rankMapper.upsertAdd(userId, targetWeek, 0L, term);
            AttendanceRank rank = rankMapper.lockByUserIdAndWeek(userId, targetWeek, term);
            long before = rank.getTotalTime();
            long after = switch (operation) {
                case "add" -> Math.addExact(before, millis);
                case "sub" -> Math.max(0L, before - millis);
                case "set" -> millis;
                default -> throw new ServiceException(CExceptionEnum.INVALID_PARAM, "不支持的操作类型: " + operation);
            };

            rank.setTotalTime(after);
            RankDTO rankDTO = new RankDTO();
            BeanUtils.copyProperties(rank, rankDTO);
            rankDTO.setUserName(user.getName());
            if (before == after) {
                return rankDTO;
            }

            rankMapper.updateById(rank);
            int status = (after > before ? UserStatusEnum.SYSTEM_GIVEN : UserStatusEnum.SYSTEM_TAKEN).getStatus();
            long now = System.currentTimeMillis();
            AttendanceRecord attendanceRecord = new AttendanceRecord(
                    generateRecordId(now, userId),
                    userId,
                    now,
                    null,
                    status,
                    operatorId,
                    term,
                    Math.abs(after - before)
            );
            recordMapper.insert(attendanceRecord);
            adminService.audit("调整签到时长", userId + " · " + term + " 第" + targetWeek
                    + "周 · " + before + " → " + after + " 毫秒");
            return rankDTO;
        });
    }

    // 每行取得成员锁后，权限检查都需看到最新提交的账号和历史记录。
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> importUser(MultipartFile file) {
        Map<String, Object> map = new HashMap<>();
        dataDao(file, map);
        return map;
    }

    @Transactional
    public Map<String, Object> deleteUser(String ids) {
        Map<String, Object> map = new HashMap<>();
        if (ids == null || ids.isBlank()) {
            map.put("result", "无效的用户ID");
            return map;
        }

        List<Long> idList = new ArrayList<>();
        for (String id : ids.split(",")) {
            String trimmed = id.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                idList.add(Long.parseLong(trimmed));
            } catch (NumberFormatException e) {
                log.warn("忽略非法用户 ID: {}", trimmed);
            }
        }

        if (idList.isEmpty()) {
            map.put("result", "无效的用户ID");
            return map;
        }

        List<User> members = userMapper.lockMembers(idList);
        for (User member : members) {
            AdminAuthContext.checkDepartment(member.getDept());
        }
        if (members.isEmpty()) {
            map.put("result", "成功删除 0 名用户");
            return map;
        }
        List<Long> lockedIds = members.stream().map(User::getId).toList();
        if (userMapper.countAdminAccounts(lockedIds) > 0) {
            throw new ServiceException(CExceptionEnum.FORBIDDEN, "请先移除关联的管理员账号");
        }
        int deleteCount = userMapper.delete(lockedIds);
        if (userMapper.countOnline(lockedIds, systemInfo.getTerm()) > 0) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "请先签退在线用户再删除");
        }
        for (User member : members) {
            adminService.audit("删除成员", member.getId().toString());
        }
        map.put("result", "成功删除 " + deleteCount + " 名用户");
        return map;
    }

    @Transactional
    public Map<String, Object> addSingleUser(User user, boolean updateOnly) {
        Map<String, Object> map = new HashMap<>();
        String validationError = validateUser(user, true);
        if (validationError != null) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, validationError);
        }

        User userExist = lockForMemberWrite(user, updateOnly);

        String info;
        if (userExist != null) {
            user.setRole(null);
            List<String> change = getChange(userExist, user);
            if (!change.isEmpty()) {
                insertMapper.updateById(user);
                adminService.audit("更新成员", user.getId().toString());
                info = user.getId() + "(" + user.getName() + "): 更新了数据(" + change + ")";
            } else {
                info = user.getId() + "(" + user.getName() + "): 数据无变化";
            }
        } else {
            user.setRole(0);
            insertMapper.insert(user);
            adminService.audit("新增成员", user.getId().toString());
            info = user.getId() + "(" + user.getName() + "): 已成功插入";
        }
        map.put("result", info);
        return map;
    }

    private User lockForMemberWrite(User user, boolean updateOnly) {
        AdminAuthContext.checkDepartment(user.getDept());
        User existing = userMapper.lockByUserId(user.getId());
        if (existing == null && updateOnly) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "成员已移除，请刷新列表");
        }
        if (existing != null) {
            AdminAuthContext.checkDepartment(existing.getDept());
        }
        if (AdminAuthContext.requireCurrent().dept() != null) {
            checkMinisterWrite(user, existing);
        }
        return existing;
    }

    private void checkMinisterWrite(User user, User existing) {
        // 删除成员后历史数据仍按学号关联，只有全局管理员可以恢复这类成员。
        if (existing == null && userMapper.hasMemberHistory(user.getId())) {
            throw new ServiceException(CExceptionEnum.FORBIDDEN, "该学号有历史记录，请联系主席团或超级管理员恢复");
        }
        boolean changesIdentity = existing == null
                || !Objects.equals(existing.getName(), user.getName())
                || !Objects.equals(existing.getEmail(), user.getEmail());
        if (changesIdentity && userMapper.countAdminAccounts(List.of(user.getId())) > 0) {
            throw new ServiceException(CExceptionEnum.FORBIDDEN, "管理员姓名和邮箱请由主席团或超级管理员维护");
        }
    }

    public void exportUsersToCsv(HttpServletResponse response, String grade) throws IOException {
        String normalizedGrade = (grade == null || grade.isBlank()) ? null : grade.trim();
        if (normalizedGrade != null && !normalizedGrade.matches("[0-9]{1,4}")) {
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "年级格式不正确");
        }
        String dept = AdminAuthContext.requireCurrent().dept();
        List<User> users = userMapper.selectList(normalizedGrade, dept);
        adminService.audit("导出成员", (dept == null ? "全部部门" : dept) + " · " + users.size() + " 人");
        response.setCharacterEncoding("UTF-8");
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"users.csv\"");

        try (PrintWriter writer = response.getWriter(); CSVWriter csvWriter = new CSVWriter(writer)) {
            String[] header = {"ID", "Name", "Dept", "Location", "Email", "Github ID", "Grade", "Learn"};
            csvWriter.writeNext(header);

            for (User user : users) {
                String[] data = {
                        sanitizeCsvCell(String.valueOf(user.getId())),
                        sanitizeCsvCell(user.getName()),
                        sanitizeCsvCell(user.getDept()),
                        sanitizeCsvCell(user.getLocation()),
                        sanitizeCsvCell(user.getEmail()),
                        sanitizeCsvCell(user.getGithubId()),
                        sanitizeCsvCell(user.getGrade()),
                        sanitizeCsvCell(user.getLearn())
                };
                csvWriter.writeNext(data);
            }
        } catch (IOException e) {
            log.error("导出用户 CSV 失败", e);
            throw e;
        }
    }

    private void dataDao(MultipartFile file, Map<String, Object> map) {
        if (file == null || file.isEmpty()) {
            map.put("info", List.of());
            map.put("result", "上传文件不能为空");
            return;
        }

        int[] sum = {0};
        int[] inCount = {0};
        int[] up = {0};
        List<String> userInfo = new ArrayList<>();

        try (InputStream inputStream = file.getInputStream()) {
            FastExcel.read(inputStream, User.class, new ReadListener<User>() {
                @Override
                public void invoke(User demoData, AnalysisContext context) {
                    sum[0]++;
                    String error = validateUser(demoData, false);
                    if (error != null) {
                        userInfo.add(error);
                        return;
                    }

                    User existing = lockForMemberWrite(demoData, false);

                    if (existing != null) {
                        demoData.setRole(null);
                        List<String> change = getChange(existing, demoData);
                        if (!change.isEmpty()) {
                            insertMapper.updateById(demoData);
                            info(userInfo, existing, "更新了数据(" + change + ")");
                            up[0]++;
                        }
                    } else {
                        demoData.setRole(0);
                        insertMapper.insert(demoData);
                        inCount[0]++;
                    }
                }

                @Override
                public void doAfterAllAnalysed(AnalysisContext context) {
                }
            }).sheet().doRead();
        } catch (IOException e) {
            log.error("批量导入用户 Excel 失败", e);
            throw new ServiceException(CExceptionEnum.INVALID_PARAM, "读取用户文件失败");
        }

        adminService.audit("批量导入成员", "新增 " + inCount[0] + " 人，更新 " + up[0] + " 人");
        map.put("info", userInfo);
        map.put("result", "总共人数:" + sum[0] + " 修改人数:" + up[0] + " 新增人数:" + inCount[0]);
    }

    private String validateUser(User user, boolean requireGrade) {
        if (user == null || isNull(user)) {
            Long id = user == null ? null : user.getId();
            String name = user == null ? null : user.getName();
            return id + "(" + name + "): 用户数据不全(除github)";
        }
        if (user.getLearn() == null || user.getLearn().isBlank()) {
            return user.getId() + "(" + user.getName() + "): 学习方向不能为空";
        }
        String grade = user.getGrade();
        if (grade == null || grade.isBlank()) {
            if (requireGrade) {
                return user.getId() + "(" + user.getName() + "): 年级不能为空";
            }
            user.setGrade(null);
        } else {
            String trimmedGrade = grade.trim();
            if (!GRADE_PATTERN.matcher(trimmedGrade).matches()) {
                return user.getId() + "(" + user.getName() + "): 年级格式不正确";
            }
            user.setGrade(trimmedGrade);
        }
        if (!checkMail(user.getEmail())) {
            return user.getId() + "(" + user.getName() + "): 邮箱检验不通过";
        }
        long studentId = user.getId();
        if (studentId < MIN_STUDENT_ID || studentId > MAX_STUDENT_ID) {
            return user.getId() + "(" + user.getName() + "): 学号长度不正确";
        }
        if (!VALID_LOCATIONS.contains(user.getLocation())) {
            return user.getId() + "(" + user.getName() + "): 所在位置存在问题";
        }
        if (!VALID_DEPTS.contains(user.getDept())) {
            return user.getId() + "(" + user.getName() + "): 所在部门存在问题";
        }
        return null;
    }

    public void info(List<String> list, User user, String msg) {
        list.add(user.getId() + "(" + user.getName() + "): " + msg);
    }

    public boolean isNull(User user) {
        return user.getId() == null
                || user.getDept() == null || user.getDept().isBlank()
                || user.getLocation() == null || user.getLocation().isBlank()
                || user.getName() == null || user.getName().isBlank()
                || user.getEmail() == null || user.getEmail().isBlank();
    }

    public boolean checkMail(String email) {
        return email != null && EMAIL_PATTERN.matcher(email.trim()).matches();
    }

    public List<String> getChange(User oU, User nU) {
        List<String> info = new ArrayList<>();
        Field[] declaredFields = User.class.getDeclaredFields();
        for (Field f : declaredFields) {
            f.setAccessible(true);
            try {
                if (!Objects.equals(f.get(oU), f.get(nU))) {
                    if (("githubId".equals(f.getName()) || "role".equals(f.getName())) && f.get(nU) == null) {
                        continue;
                    }
                    info.add(f.get(oU) + "->" + f.get(nU));
                }
            } catch (IllegalAccessException e) {
                log.error("比较用户字段变更失败: field={}", f.getName(), e);
            }
        }
        return info;
    }

    private Object lockFor(Long userId) {
        int idx = Math.floorMod(Long.hashCode(userId), userLocks.length);
        return userLocks[idx];
    }

    private void evictExpiredDefenders(long now) {
        if (defenderMap.size() > DEFENDER_CLEANUP_THRESHOLD) {
            defenderMap.entrySet().removeIf(entry -> now - entry.getValue() > DEFEND_WINDOW_MS);
        }
    }

    private String generateRecordId(long timestamp, Long userId) {
        return timestamp + "_" + userId + "_" + (RECORD_ID_SEQ.incrementAndGet() & 0xFFFF);
    }

    private String sanitizeCsvCell(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String stripped = value.stripLeading();
        if (stripped.isEmpty()) {
            return value;
        }
        char first = stripped.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@'
                || value.charAt(0) == '\t' || value.charAt(0) == '\r' || value.charAt(0) == '\n') {
            return "'" + value;
        }
        return value;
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
