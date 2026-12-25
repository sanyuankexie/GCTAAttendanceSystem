package org.sanyuankexie.attendance.model;

import cn.idev.excel.annotation.ExcelProperty;
import cn.idev.excel.annotation.write.style.ContentFontStyle;
import cn.idev.excel.annotation.write.style.HeadFontStyle;
import cn.idev.excel.annotation.write.style.HeadStyle;
import cn.idev.excel.enums.BooleanEnum;
import cn.idev.excel.enums.poi.FillPatternTypeEnum;
import lombok.Data;

@Data
@HeadStyle(fillPatternType = FillPatternTypeEnum.SOLID_FOREGROUND, fillForegroundColor = 9)
@HeadFontStyle(fontHeightInPoints = 11, bold = BooleanEnum.FALSE, fontName = "微软雅黑")
@ContentFontStyle(fontName = "微软雅黑")
public class TermRankExport {

    @ExcelProperty("学号")
    private Long id;

    @ExcelProperty("姓名")
    private String name;

    @ExcelProperty("部门")
    private String dept;

    @ExcelProperty("总时长")
    private String totalTime;

    @ExcelProperty("周数")
    private Integer totalWeeks;

    @ExcelProperty("每周平均时长")
    private String avgTimePerWeek;

    @ExcelProperty("每周最大时长")
    private String maxTimePerWeek;

    @ExcelProperty("每周最小时长")
    private String minTimePerWeek;
}
