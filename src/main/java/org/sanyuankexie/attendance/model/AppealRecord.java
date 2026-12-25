package org.sanyuankexie.attendance.model;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.List;

@Data
@TableName(autoResultMap = true)
public class AppealRecord {
    private String id;
    private String signRecordId;
    private User appealUser;
    private String requireAddTime;
    /** 2: rejected, 1: approved, 0: pending, -1: submit failed, -2: abnormal */
    private int status;
    private List<String> appealImageUrls;
    private String reason;
    private User operator;
    private long appealTime;
    private long dealTime;
    private String realAddTime;
    private String failedReason;
    private String term;
}
