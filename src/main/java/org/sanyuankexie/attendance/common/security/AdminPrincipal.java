package org.sanyuankexie.attendance.common.security;

public record AdminPrincipal(long userId, int role, String dept, String version) {
    public static final int SUPER = 1;
    public static final int PRESIDIUM = 2;
    public static final int MINISTER = 3;
}
