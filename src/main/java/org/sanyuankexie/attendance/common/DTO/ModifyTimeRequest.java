package org.sanyuankexie.attendance.common.DTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ModifyTimeRequest(
        @NotBlank(message = "operation 不能为空")
        String operation,
        @NotNull(message = "userId 不能为空")
        Long userId,
        @NotBlank(message = "time 不能为空")
        String time,
        String token,
        Integer week
) {
}
