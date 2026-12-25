package org.sanyuankexie.attendance.model;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName(autoResultMap = true)
public class AttendanceRecord {
    private String id;
    private Long userId;
    private Long start;
    private Long end;
    private int status;
    private Long operatorId;
    private String term;
    private Object accumulatedTime;
}
