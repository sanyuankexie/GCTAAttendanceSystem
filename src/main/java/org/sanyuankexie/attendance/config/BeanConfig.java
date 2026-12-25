package org.sanyuankexie.attendance.config;

import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.helper.TimeHelper;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

@Configuration
@Slf4j
public class BeanConfig {
    private static final ZoneId SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TERM_START_FORMATTER = DateTimeFormatter
            .ofPattern("uuuu-M-d")
            .withResolverStyle(ResolverStyle.STRICT);
    // 2021-03-01 00:00:00 Asia/Shanghai
    private static final long FALLBACK_START_TIMESTAMP = 1614528000000L;

    private final SystemInfo systemInfo;
    private final Environment environment;

    public BeanConfig(SystemInfo systemInfo, Environment environment) {
        this.systemInfo = systemInfo;
        this.environment = environment;
    }

    @Bean
    public TimeHelper getTimerHelper() {
        String week = systemInfo.getWeek();
        if (week == null || week.isBlank()) {
            boolean nonProd = environment.acceptsProfiles(Profiles.of("dev", "test", "local"));
            if (nonProd) {
                log.error("attendance.week is blank in non-prod profile; falling back to default term start (2021-03-01)");
                return new TimeHelper(FALLBACK_START_TIMESTAMP);
            }
            log.error("attendance.week is missing or blank; configure attendance.week in yyyy-M-d format");
            throw new IllegalStateException("attendance.week must not be blank");
        }
        try {
            LocalDate startDate = LocalDate.parse(week.trim(), TERM_START_FORMATTER);
            long startTimestamp = startDate.atStartOfDay(SHANGHAI_ZONE).toInstant().toEpochMilli();
            return new TimeHelper(startTimestamp);
        } catch (DateTimeParseException e) {
            log.error("Invalid attendance.week '{}'; expected strict yyyy-M-d date format", week, e);
            throw new IllegalStateException("Invalid attendance.week: " + week, e);
        }
    }
}
