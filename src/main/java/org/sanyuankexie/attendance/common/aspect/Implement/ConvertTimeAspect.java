package org.sanyuankexie.attendance.common.aspect.Implement;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.sanyuankexie.attendance.common.DTO.RankDTO;
import org.sanyuankexie.attendance.common.DTO.RecordDTO;
import org.sanyuankexie.attendance.common.api.ResultVO;
import org.sanyuankexie.attendance.common.helper.ClassHelper;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Component
@Aspect
@Order(1)
@Slf4j
public class ConvertTimeAspect {
    private static final BigDecimal MILLIS_PER_HOUR = BigDecimal.valueOf(3_600_000L);
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));

    @Pointcut("@annotation(org.sanyuankexie.attendance.common.aspect.annotation.ConvertTime)")
    public void thePointCut() {
    }

    @AfterReturning(pointcut = "thePointCut()", returning = "res")
    public void doAfterReturning(JoinPoint joinPoint, Object res) throws NoSuchFieldException {
        if (!(res instanceof ResultVO<?> resultVO)) {
            return;
        }
        Object data = resultVO.getData();
        if (data == null) {
            return;
        }
        if (data instanceof RankDTO) {
            Field[] fields = {
                    ClassHelper.getObjectField(data, "totalTime"),
                    ClassHelper.getObjectField(data, "accumulatedTime")
            };
            modifiedTimestampToHours(fields, data);
        } else if (data instanceof RecordDTO) {
            Field[] fields = {
                    ClassHelper.getObjectField(data, "start"),
                    ClassHelper.getObjectField(data, "end")
            };
            modifiedTimestampToDate(fields, data);
        } else if (data instanceof List<?> dataList) {
            for (Object item : dataList) {
                if (item instanceof RankDTO) {
                    try {
                        Field totalTimeField = ClassHelper.getObjectField(item, "totalTime");
                        totalTimeField.setAccessible(true);
                        Object rawValue = totalTimeField.get(item);
                        if (rawValue instanceof Number number) {
                            totalTimeField.set(item, formatMillisToHours(number.longValue()));
                        }
                    } catch (NoSuchFieldException | IllegalAccessException e) {
                        log.error("Failed to convert totalTime on RankDTO list item", e);
                    }
                }
            }
        }
    }

    private void modifiedTimestampToHours(Field[] fields, Object target) {
        for (Field field : fields) {
            try {
                field.setAccessible(true);
                Object rawValue = field.get(target);
                if (rawValue instanceof Number number) {
                    field.set(target, formatMillisToHours(number.longValue()));
                }
            } catch (IllegalAccessException e) {
                log.error("Failed to convert field '{}' to hours", field.getName(), e);
            }
        }
    }

    public void modifiedTimestampToDate(Field[] fields, Object target) {
        for (Field field : fields) {
            try {
                field.setAccessible(true);
                Object rawValue = field.get(target);
                if (rawValue instanceof Number number) {
                    field.set(target, getTime(number.longValue()));
                }
            } catch (IllegalAccessException e) {
                log.error("Failed to convert field '{}' to date string", field.getName(), e);
            }
        }
    }

    public String getTime(long timestamp) {
        return DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(timestamp));
    }

    public static String formatMillisToHours(long millis) {
        return BigDecimal.valueOf(millis)
                .divide(MILLIS_PER_HOUR, 2, RoundingMode.HALF_UP)
                .toPlainString();
    }
}
