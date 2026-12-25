package org.sanyuankexie.attendance.common.DTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record LoginRequest(
        @NotNull(message = "id 不能为空")
        Long id,
        @NotBlank(message = "password 不能为空")
        String password
) {
}
