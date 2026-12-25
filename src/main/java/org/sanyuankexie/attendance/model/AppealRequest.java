package org.sanyuankexie.attendance.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class AppealRequest {
    private String signRecordId;

    @Valid
    @NotNull(message = "申诉人不能为空")
    private User appealUser;

    @NotBlank(message = "需要补加的时长不能为空")
    private String requireAddTime;

    private List<String> appealImageUrls;

    @NotBlank(message = "申诉理由不能为空")
    private String reason;
}
