package org.sanyuankexie.attendance.common.DTO;

import jakarta.validation.constraints.NotNull;

public record SignOutRequest(
        @NotNull(message = "userId 不能为空")
        Long userId
) {
}
