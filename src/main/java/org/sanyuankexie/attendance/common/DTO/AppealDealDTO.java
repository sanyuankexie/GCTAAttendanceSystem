package org.sanyuankexie.attendance.common.DTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class AppealDealDTO {
    private Long operatorId;

    @NotBlank(message = "处理的申诉编号不能为空")
    private String dealAppealId;

    @NotNull(message = "处理结果不能为空")
    private Boolean result;

    private String failedReason;

    private String realAddTime;
}
