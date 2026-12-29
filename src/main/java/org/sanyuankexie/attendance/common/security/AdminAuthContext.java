package org.sanyuankexie.attendance.common.security;

import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;

import java.util.Optional;

public final class AdminAuthContext {
    private static final ThreadLocal<AdminPrincipal> CURRENT = new ThreadLocal<>();

    private AdminAuthContext() {
    }

    public static void set(AdminPrincipal principal) {
        CURRENT.set(principal);
    }

    public static Optional<AdminPrincipal> get() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static AdminPrincipal requireCurrent() {
        AdminPrincipal principal = CURRENT.get();
        if (principal == null) {
            throw new ServiceException(CExceptionEnum.UNAUTHORIZED);
        }
        return principal;
    }

    public static long requireCurrentUserId() {
        return requireCurrent().userId();
    }

    public static void checkDepartment(String dept) {
        String scope = requireCurrent().dept();
        if (scope != null && !scope.equals(dept)) {
            throw new ServiceException(CExceptionEnum.FORBIDDEN);
        }
    }

    public static void clear() {
        CURRENT.remove();
    }
}
