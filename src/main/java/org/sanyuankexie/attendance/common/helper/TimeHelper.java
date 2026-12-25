package org.sanyuankexie.attendance.common.helper;

import java.util.Calendar;
import java.util.TimeZone;

public class TimeHelper {
    private static final TimeZone SHANGHAI_TZ = TimeZone.getTimeZone("Asia/Shanghai");
    private static final long SECONDS_PER_WEEK = 3600L * 24 * 7;
    private static final long THIRTY_MINUTES_MS = 30L * 60 * 1000;

    private final long defaultTime;

    public TimeHelper(Long defaultTime) {
        this.defaultTime = defaultTime;
    }

    public int getWeek(Long now) {
        if (now == null) {
            return 0;
        }
        long elapsedSeconds = Math.floorDiv(now - defaultTime, 1000L);
        return (int) Math.floorDiv(elapsedSeconds, SECONDS_PER_WEEK) + 1;
    }

    public int getNowWeek() {
        return getWeek(System.currentTimeMillis());
    }

    public boolean noAllSign(Long time) {
        if (time == null) {
            return true;
        }
        Calendar calendar = Calendar.getInstance(SHANGHAI_TZ);
        calendar.setTimeInMillis(time);
        int dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK);
        calendar.set(Calendar.HOUR_OF_DAY, 6);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        long min = calendar.getTimeInMillis();

        calendar.set(Calendar.HOUR_OF_DAY, 23);
        calendar.set(Calendar.MINUTE, 30);
        long max = calendar.getTimeInMillis();
        if (dayOfWeek == Calendar.FRIDAY || dayOfWeek == Calendar.SATURDAY) {
            max += THIRTY_MINUTES_MS;
        }
        return time < min || time >= max;
    }

    public boolean noStart(Long time) {
        return time == null || defaultTime > time;
    }
}
