package org.sanyuankexie.attendance.service;

import org.sanyuankexie.attendance.common.DTO.RecordDTO;
import org.sanyuankexie.attendance.common.DTO.UserStatusDTO;
import org.sanyuankexie.attendance.common.DTO.UserStatusEnum;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.common.helper.TimeHelper;
import org.sanyuankexie.attendance.mapper.AttendanceRecordMapper;
import org.sanyuankexie.attendance.mapper.UserMapper;
import org.sanyuankexie.attendance.model.AttendanceRecord;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.model.User;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class AttendanceRecordService {

    private static final BigDecimal MILLIS_PER_HOUR = BigDecimal.valueOf(3_600_000L);
    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));

    private final UserMapper userMapper;
    private final AttendanceRecordMapper recordMapper;
    private final TimeHelper timeHelper;
    private final SystemInfo systemInfo;

    public AttendanceRecordService(
            UserMapper userMapper,
            AttendanceRecordMapper recordMapper,
            TimeHelper timeHelper,
            SystemInfo systemInfo
    ) {
        this.userMapper = userMapper;
        this.recordMapper = recordMapper;
        this.timeHelper = timeHelper;
        this.systemInfo = systemInfo;
    }

    public AttendanceRecord getOnlineRecordByUserId(Long userId) {
        if (userMapper.selectByUserId(userId) == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, userId);
        }
        return recordMapper.selectByUserIdAndStatus(userId, UserStatusEnum.ONLINE.getStatus(), systemInfo.getTerm());
    }

    public List<RecordDTO> selectRecordListByUserId(Long userId) {
        return selectRecordListByUserId(userId, systemInfo.getTerm());
    }

    public List<RecordDTO> selectRecordListByUserId(Long userId, String term) {
        if (userMapper.selectByUserId(userId) == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, userId);
        }
        List<RecordDTO> recordDTOList = recordMapper.selectRecordListByUserId(userId, term, systemInfo.getTerm());
        for (RecordDTO item : recordDTOList) {
            UserStatusEnum status = item.getStatus();
            Long startMillis = toLong(item.getStart());
            Long endMillis = toLong(item.getEnd());

            if (status == UserStatusEnum.OFFLINE && startMillis != null && endMillis != null) {
                item.setAccumulatedTime(formatHours(Math.max(0L, endMillis - startMillis)));
            } else if (status == UserStatusEnum.SYSTEM_GIVEN || status == UserStatusEnum.SYSTEM_TAKEN) {
                Long accumulated = toLong(item.getAccumulatedTime());
                if (accumulated != null) {
                    item.setAccumulatedTime(formatHours(accumulated));
                }
            }

            if (startMillis != null) {
                item.setStart(DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(startMillis)));
            }
            if (endMillis != null) {
                item.setEnd(DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(endMillis)));
            }
        }
        return recordDTOList;
    }

    public RecordDTO getUserStatus(Long userId) {
        User user = userMapper.selectByUserId(userId);
        if (user == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, userId);
        }
        AttendanceRecord record = recordMapper.selectByUserIdAndStatus(userId, UserStatusEnum.ONLINE.getStatus(), systemInfo.getTerm());
        RecordDTO recordDTO = new RecordDTO();
        if (record != null) {
            BeanUtils.copyProperties(record, recordDTO);
            recordDTO.setStatus(UserStatusEnum.getStatus(record.getStatus()));
            recordDTO.setUserName(user.getName());
        } else {
            recordDTO.setUserId(user.getId());
            recordDTO.setStatus(UserStatusEnum.OFFLINE);
            recordDTO.setUserName(user.getName());
        }
        return recordDTO;
    }

    public UserStatusDTO isOnlineByUserId(Long userId) {
        User user = userMapper.selectByUserId(userId);
        if (user == null) {
            throw new ServiceException(CExceptionEnum.USER_ID_NO_EXIST, userId);
        }
        AttendanceRecord record = recordMapper.selectByUserIdAndStatus(userId, UserStatusEnum.ONLINE.getStatus(), systemInfo.getTerm());
        UserStatusDTO userStatusDTO = new UserStatusDTO();
        if (record != null) {
            BeanUtils.copyProperties(record, userStatusDTO);
            userStatusDTO.setUserName(user.getName());
            userStatusDTO.setWeek(timeHelper.getNowWeek());
        } else {
            userStatusDTO.setUserId(user.getId());
            userStatusDTO.setStatus(UserStatusEnum.OFFLINE.getStatus());
            userStatusDTO.setUserName(user.getName());
            userStatusDTO.setWeek(timeHelper.getNowWeek());
        }
        return userStatusDTO;
    }

    public void insert(AttendanceRecord record) {
        recordMapper.insert(record);
    }

    public void updateById(AttendanceRecord record) {
        recordMapper.updateById(record);
    }

    public List<String> getTerm(Long userId) {
        return recordMapper.selectTerm(userId);
    }

    private String formatHours(long millis) {
        return BigDecimal.valueOf(millis)
                .divide(MILLIS_PER_HOUR, 2, RoundingMode.HALF_UP)
                .toPlainString();
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
