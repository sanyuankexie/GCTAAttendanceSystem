package org.sanyuankexie.attendance;

import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.common.DTO.RankDTO;
import org.sanyuankexie.attendance.common.DTO.RecordDTO;
import org.sanyuankexie.attendance.common.DTO.UserStatusEnum;
import org.sanyuankexie.attendance.common.api.ResultVO;
import org.sanyuankexie.attendance.common.aspect.Implement.ConvertTimeAspect;
import org.sanyuankexie.attendance.common.handler.UserStatusHandler;
import org.sanyuankexie.attendance.common.helper.ResultHelper;
import org.sanyuankexie.attendance.common.helper.TimeHelper;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TimeHelperAndHandlerTest {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private static long shanghaiMillis(int year, int month, int day, int hour, int minute, int second) {
        return LocalDateTime.of(year, month, day, hour, minute, second)
                .atZone(SHANGHAI)
                .toInstant()
                .toEpochMilli();
    }

    @Test
    void getWeekCalculatesCurrentLaterAndPreSemesterWeeksCorrectly() {
        long termStart = shanghaiMillis(2024, 2, 26, 0, 0, 0);
        TimeHelper helper = new TimeHelper(termStart);

        assertThat(helper.getWeek(null)).isEqualTo(0);
        assertThat(helper.getWeek(termStart)).isEqualTo(1);
        assertThat(helper.getWeek(shanghaiMillis(2024, 3, 3, 23, 59, 59))).isEqualTo(1);
        assertThat(helper.getWeek(shanghaiMillis(2024, 3, 4, 0, 0, 0))).isEqualTo(2);
        assertThat(helper.getWeek(shanghaiMillis(2024, 3, 25, 12, 0, 0))).isEqualTo(5);

        // Timestamps before semester start must return <= 0, never 1
        assertThat(helper.getWeek(termStart - 1_000L)).isLessThanOrEqualTo(0);
        assertThat(helper.getWeek(shanghaiMillis(2024, 2, 25, 23, 59, 59))).isEqualTo(0);
        assertThat(helper.getWeek(shanghaiMillis(2024, 2, 18, 12, 0, 0))).isEqualTo(-1);
    }

    @Test
    void noAllSignEvaluatesProvidedTimestampNotCurrentClock() {
        TimeHelper helper = new TimeHelper(shanghaiMillis(2024, 2, 26, 0, 0, 0));

        assertThat(helper.noAllSign(null)).isTrue();

        // Weekday: Wednesday 2024-03-06 (allowed [06:00:00, 23:30:00))
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 0, 0, 0))).isTrue();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 5, 59, 59))).isTrue();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 6, 0, 0))).isFalse();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 14, 30, 0))).isFalse();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 23, 30, 0) - 1)).isFalse();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 23, 30, 0))).isTrue();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 23, 30, 1))).isTrue();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 6, 23, 59, 0))).isTrue();

        // Friday 2024-03-08 (allowed 06:00:00 - 24:00:00)
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 8, 5, 59, 59))).isTrue();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 8, 6, 0, 0))).isFalse();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 8, 23, 45, 0))).isFalse();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 8, 23, 59, 59))).isFalse();

        // Saturday 2024-03-09 (allowed 06:00:00 - 24:00:00)
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 9, 2, 0, 0))).isTrue();
        assertThat(helper.noAllSign(shanghaiMillis(2024, 3, 9, 23, 59, 0))).isFalse();
    }

    @Test
    void noStartHandlesNullBeforeAtAndAfterTermStart() {
        long termStart = shanghaiMillis(2024, 2, 26, 0, 0, 0);
        TimeHelper helper = new TimeHelper(termStart);

        assertThat(helper.noStart(null)).isTrue();
        assertThat(helper.noStart(termStart - 1L)).isTrue();
        assertThat(helper.noStart(termStart)).isFalse();
        assertThat(helper.noStart(termStart + 10_000L)).isFalse();
    }

    @Test
    void userStatusHandlerReturnsNullOnSqlNullAndMapsValidCodes() throws Exception {
        UserStatusHandler handler = new UserStatusHandler();

        ResultSet nullRs = mock(ResultSet.class);
        when(nullRs.getInt("status")).thenReturn(0);
        when(nullRs.wasNull()).thenReturn(true);
        assertThat(handler.getNullableResult(nullRs, "status")).isNull();

        ResultSet nullIdxRs = mock(ResultSet.class);
        when(nullIdxRs.getInt(1)).thenReturn(0);
        when(nullIdxRs.wasNull()).thenReturn(true);
        assertThat(handler.getNullableResult(nullIdxRs, 1)).isNull();

        CallableStatement nullCs = mock(CallableStatement.class);
        when(nullCs.getInt(1)).thenReturn(0);
        when(nullCs.wasNull()).thenReturn(true);
        assertThat(handler.getNullableResult(nullCs, 1)).isNull();

        for (UserStatusEnum expected : new UserStatusEnum[]{
                UserStatusEnum.ONLINE,
                UserStatusEnum.OFFLINE,
                UserStatusEnum.FORCE_OFFLINE,
                UserStatusEnum.SYSTEM_GIVEN,
                UserStatusEnum.SYSTEM_TAKEN
        }) {
            ResultSet rs = mock(ResultSet.class);
            when(rs.getInt("status")).thenReturn(expected.getStatus());
            when(rs.wasNull()).thenReturn(false);
            assertThat(handler.getNullableResult(rs, "status")).isEqualTo(expected);
        }

        ResultSet unknownRs = mock(ResultSet.class);
        when(unknownRs.getInt("status")).thenReturn(77);
        when(unknownRs.wasNull()).thenReturn(false);
        assertThat(handler.getNullableResult(unknownRs, "status")).isEqualTo(UserStatusEnum.UNKNOWN);

        PreparedStatement ps = mock(PreparedStatement.class);
        handler.setNonNullParameter(ps, 2, UserStatusEnum.ONLINE, null);
        verify(ps).setInt(2, 1);
    }

    @Test
    void convertTimeAspectIsThreadSafeUnderConcurrentLoad() throws Exception {
        ConvertTimeAspect aspect = new ConvertTimeAspect();
        int threadCount = 16;
        int iterationsPerThread = 200;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);

        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < threadCount; t++) {
                final int threadIdx = t;
                tasks.add(() -> {
                    for (int i = 0; i < iterationsPerThread; i++) {
                        long totalMillis = (i % 10 == 0) ? 0L : (threadIdx + 1) * 3_600_000L + 1_800_000L;
                        String expectedTotal = (i % 10 == 0)
                                ? "0.00"
                                : String.format("%d.50", threadIdx + 1);

                        RankDTO rankDTO = new RankDTO();
                        rankDTO.setTotalTime(totalMillis);
                        rankDTO.setAccumulatedTime(900_000L);
                        ResultVO<RankDTO> rankResult = ResultHelper.success(rankDTO);
                        aspect.doAfterReturning(null, rankResult);

                        assertThat(rankDTO.getTotalTime()).isEqualTo(expectedTotal);
                        assertThat(rankDTO.getAccumulatedTime()).isEqualTo("0.25");

                        RankDTO listItem = new RankDTO();
                        listItem.setTotalTime(0L);
                        ResultVO<List<RankDTO>> listResult = ResultHelper.success(List.of(listItem));
                        aspect.doAfterReturning(null, listResult);
                        assertThat(listItem.getTotalTime()).isEqualTo("0.00");

                        RecordDTO recordDTO = new RecordDTO();
                        recordDTO.setStart(shanghaiMillis(2024, 3, 6, 9, 15, 30));
                        recordDTO.setEnd(shanghaiMillis(2024, 3, 6, 11, 45, 0));
                        ResultVO<RecordDTO> recordResult = ResultHelper.success(recordDTO);
                        aspect.doAfterReturning(null, recordResult);
                        assertThat(recordDTO.getStart()).isEqualTo("2024-03-06 09:15:30");
                        assertThat(recordDTO.getEnd()).isEqualTo("2024-03-06 11:45:00");
                    }
                    return null;
                });
            }

            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
