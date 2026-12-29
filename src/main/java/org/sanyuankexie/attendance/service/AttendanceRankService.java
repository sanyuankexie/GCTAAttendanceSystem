package org.sanyuankexie.attendance.service;

import cn.idev.excel.ExcelWriter;
import cn.idev.excel.FastExcel;
import cn.idev.excel.write.metadata.WriteSheet;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.DTO.RankDTO;
import org.sanyuankexie.attendance.common.DTO.RecordDTO;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.common.helper.TimeHelper;
import org.sanyuankexie.attendance.common.security.AdminAuthContext;
import org.sanyuankexie.attendance.mapper.AttendanceRankMapper;
import org.sanyuankexie.attendance.mapper.AttendanceRecordMapper;
import org.sanyuankexie.attendance.model.AttendanceRank;
import org.sanyuankexie.attendance.model.RankExport;
import org.sanyuankexie.attendance.model.SystemInfo;
import org.sanyuankexie.attendance.model.TermRankExport;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class AttendanceRankService {

    private final AttendanceRankMapper rankMapper;
    private final AttendanceRecordMapper recordMapper;
    private final SystemInfo systemInfo;
    private final TimeHelper timeHelper;
    private final AdminService adminService;

    public AttendanceRankService(
            AdminService adminService,
            TimeHelper timeHelper,
            SystemInfo systemInfo,
            AttendanceRankMapper rankMapper,
            AttendanceRecordMapper recordMapper
    ) {
        this.adminService = adminService;
        this.timeHelper = timeHelper;
        this.systemInfo = systemInfo;
        this.rankMapper = rankMapper;
        this.recordMapper = recordMapper;
    }

    public List<RankDTO> getTopFive() {
        List<RankDTO> rankDTOList = rankMapper.getTopFive(
                timeHelper.getNowWeek(),
                systemInfo.getTerm(),
                currentGrade()
        );
        if (rankDTOList == null) {
            return Collections.emptyList();
        }
        List<RankDTO> resList = new ArrayList<>();
        int validCount = 0;
        for (RankDTO self : rankDTOList) {
            if (!"5109".equals(self.getUserLocation())) {
                validCount++;
            }
            resList.add(self);
            if (validCount >= 5 || resList.size() >= 10) {
                break;
            }
        }
        return resList;
    }

    public List<RankDTO> getTopFiveOfOldMan() {
        return rankMapper.getTopOldFive(
                timeHelper.getNowWeek(),
                systemInfo.getTerm(),
                currentGrade()
        );
    }

    public List<RankDTO> getRank(String scope) {
        List<RankDTO> fullRank = rankMapper.getFullRank(
                timeHelper.getNowWeek(),
                systemInfo.getTerm(),
                currentGrade()
        );
        if (fullRank == null) {
            return Collections.emptyList();
        }
        String normalizedScope = scope == null ? "" : scope.trim();
        if ("freshman".equalsIgnoreCase(normalizedScope)) {
            return fullRank.stream()
                    .filter(item -> Boolean.FALSE.equals(item.getSenior()))
                    .toList();
        }
        if ("senior".equalsIgnoreCase(normalizedScope)) {
            return fullRank.stream()
                    .filter(item -> Boolean.TRUE.equals(item.getSenior()))
                    .toList();
        }
        return fullRank;
    }

    public AttendanceRank selectByUserIdAndWeek(Long userId, int week) {
        return rankMapper.selectByUserIdAndWeek(userId, week, systemInfo.getTerm());
    }

    public void insert(AttendanceRank rank) {
        rankMapper.insert(rank);
    }

    public void updateById(AttendanceRank rank) {
        rankMapper.updateById(rank);
    }

    public List<RecordDTO> getOnlineUserList() {
        return recordMapper.selectOnlineRecord(systemInfo.getTerm());
    }

    public ByteArrayOutputStream generateLastWeekRankExcelBytes(String term, int week) {
        int grade = gradeForTerm(term);
        List<RankExport> newWeekRank = rankMapper.getNewWeekRank(term, null, week, grade);
        List<RankExport> oldWeekRank = rankMapper.getOldWeekRank(term, null, week, grade);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ExcelWriter excelWriter = FastExcel.write(out, RankExport.class).build()) {
            WriteSheet newRank = FastExcel.writerSheet("新人").build();
            WriteSheet oldRank = FastExcel.writerSheet("老人").build();
            excelWriter.write(newWeekRank, newRank);
            excelWriter.write(oldWeekRank, oldRank);
        } catch (Exception e) {
            log.error("生成周报 Excel 失败: term={}, week={}", term, week, e);
            return null;
        }
        return out;
    }

    public void dowRank(String term, Integer week, HttpServletResponse resp) throws IOException {
        String resolvedTerm = (term == null || term.isBlank()) ? systemInfo.getTerm() : term;
        int requestedWeek = week == null ? -1 : week;
        int currentWeek = timeHelper.getNowWeek();
        boolean currentTerm = systemInfo.getTerm().equals(resolvedTerm);
        int targetWeek = requestedWeek <= 0 ? requestedWeek + currentWeek : requestedWeek;

        boolean isThisWeek = currentTerm && targetWeek == currentWeek;
        if (targetWeek <= 0 || (currentTerm && targetWeek > currentWeek)) {
            throw new ServiceException(CExceptionEnum.DATE_ERR);
        }

        String dept = AdminAuthContext.requireCurrent().dept();
        int grade = gradeForTerm(resolvedTerm);
        List<RankExport> newWeekRank = rankMapper.getNewWeekRank(resolvedTerm, dept, targetWeek, grade);
        List<RankExport> oldWeekRank = rankMapper.getOldWeekRank(resolvedTerm, dept, targetWeek, grade);

        adminService.audit("导出周报", resolvedTerm + " 第" + targetWeek + "周 · " + (dept == null ? "全部部门" : dept));
        String label = formatTermLabel(resolvedTerm);
        String filename = URLEncoder.encode(label + "第" + targetWeek + "周.xlsx", StandardCharsets.UTF_8);
        resp.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        resp.setHeader("Content-Disposition", "attachment;filename=" + filename);

        try (ExcelWriter excelWriter = FastExcel.write(resp.getOutputStream(), RankExport.class).build()) {
            WriteSheet newRank = FastExcel.writerSheet(isThisWeek ? "新人(本周未截止)" : "新人").build();
            WriteSheet oldRank = FastExcel.writerSheet(isThisWeek ? "老人(本周未截止)" : "老人").build();
            excelWriter.write(newWeekRank, newRank);
            excelWriter.write(oldWeekRank, oldRank);
        } catch (IOException e) {
            log.error("导出周打卡排行榜失败: term={}, week={}", resolvedTerm, targetWeek, e);
            throw e;
        }
    }

    public void getTermRankWithWeeklyStats(
            String term,
            Integer startWeek,
            Integer endWeek,
            HttpServletResponse resp
    ) throws IOException {
        String resolvedTerm = (term == null || term.isBlank()) ? systemInfo.getTerm() : term;

        if (startWeek == null || endWeek == null || startWeek <= 0 || startWeek > endWeek) {
            throw new ServiceException(CExceptionEnum.DATE_ERR);
        }

        String dept = AdminAuthContext.requireCurrent().dept();
        List<TermRankExport> termRank = rankMapper.getTermRankWithWeeklyStats(
                resolvedTerm,
                dept,
                gradeForTerm(resolvedTerm),
                startWeek,
                endWeek
        );

        adminService.audit("导出学期统计", resolvedTerm + " 第" + startWeek + "-" + endWeek
                + "周 · " + (dept == null ? "全部部门" : dept));
        String label = formatTermLabel(resolvedTerm);
        String filename = URLEncoder.encode(
                label + "第" + startWeek + "-" + endWeek + "周.xlsx",
                StandardCharsets.UTF_8
        );
        resp.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        resp.setHeader("Content-Disposition", "attachment;filename=" + filename);

        try (ExcelWriter excelWriter = FastExcel.write(resp.getOutputStream(), TermRankExport.class).build()) {
            WriteSheet sheet = FastExcel.writerSheet(
                    String.format("新人，从%d周到%d周", startWeek, endWeek)
            ).build();
            excelWriter.write(termRank, sheet);
        } catch (IOException e) {
            log.error("导出学期打卡统计失败: term={}, startWeek={}, endWeek={}", resolvedTerm, startWeek, endWeek, e);
            throw e;
        }
    }

    // Older imports may use four-digit admission years. Ranking queries accept both forms.
    private int currentGrade() {
        int grade = systemInfo.getGrade();
        return grade >= 2000 && grade <= 2099 ? grade - 2000 : grade;
    }

    private int gradeForTerm(String term) {
        if (systemInfo.getTerm().equals(term)) {
            return currentGrade();
        }
        int years = academicYear(term) - academicYear(systemInfo.getTerm());
        return currentGrade() + years;
    }

    private int academicYear(String term) {
        if (!term.matches("[0-9]{4}_[0-9]{4}_[12]")) {
            throw new ServiceException(CExceptionEnum.DATE_ERR);
        }
        int year = Integer.parseInt(term.substring(0, 4));
        if (Integer.parseInt(term.substring(5, 9)) != year + 1) {
            throw new ServiceException(CExceptionEnum.DATE_ERR);
        }
        return year;
    }

    private String formatTermLabel(String term) {
        if (term == null || term.isBlank()) {
            return "unknown";
        }
        String[] parts = term.split("_");
        if (parts.length < 3) {
            return term;
        }
        return parts[0] + "-" + parts[1] + ("1".equals(parts[2]) ? "上学期" : "下学期");
    }
}
