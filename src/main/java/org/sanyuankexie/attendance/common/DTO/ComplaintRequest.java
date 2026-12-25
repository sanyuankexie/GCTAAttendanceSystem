package org.sanyuankexie.attendance.common.DTO;

import jakarta.validation.constraints.NotNull;

public record ComplaintRequest(
        @NotNull(message = "targetUserId 不能为空")
        Long targetUserId,
        @NotNull(message = "operatorUserId 不能为空")
        Long operatorUserId
) {
}
