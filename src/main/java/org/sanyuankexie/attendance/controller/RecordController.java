package org.sanyuankexie.attendance.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.sanyuankexie.attendance.common.DTO.RankDTO;
import org.sanyuankexie.attendance.common.DTO.RecordDTO;
import org.sanyuankexie.attendance.common.DTO.UserStatusDTO;
import org.sanyuankexie.attendance.common.api.ResultVO;
import org.sanyuankexie.attendance.common.aspect.annotation.ConvertTime;
import org.sanyuankexie.attendance.common.helper.ResultHelper;
import org.sanyuankexie.attendance.service.AttendanceRankService;
import org.sanyuankexie.attendance.service.AttendanceRecordService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping(value = "/api/record")
public class RecordController {

    private final AttendanceRecordService recordService;
    private final AttendanceRankService rankService;

    public RecordController(AttendanceRecordService recordService, AttendanceRankService rankService) {
        this.recordService = recordService;
        this.rankService = rankService;
    }

    @GetMapping(value = "/{userId}")
    public ResultVO<List<RecordDTO>> record(@PathVariable Long userId) {
        return ResultHelper.success(recordService.selectRecordListByUserId(userId), "成功获取个人数据");
    }

    @GetMapping("/{userId}/{term}")
    public ResultVO<List<RecordDTO>> recordTerm(@PathVariable Long userId, @PathVariable String term) {
        return ResultHelper.success(recordService.selectRecordListByUserId(userId, term), "成功获取个人数据");
    }

    @ConvertTime
    @GetMapping("/topFive")
    public ResultVO<List<RankDTO>> getTopFive(@RequestParam(value = "old-man", defaultValue = "false") boolean oldMan) {
        if (!oldMan) {
            return ResultHelper.success(rankService.getTopFive(), "成功获取有效排行榜");
        }
        return ResultHelper.success(rankService.getTopFiveOfOldMan(), "成功获取老人有效排行榜");
    }

    @ConvertTime
    @GetMapping("/rank")
    public ResultVO<List<RankDTO>> getRank(@RequestParam(value = "scope", defaultValue = "all") String scope) {
        return ResultHelper.success(rankService.getRank(scope), "成功获取排行榜");
    }

    @GetMapping("/online")
    public ResultVO<List<RecordDTO>> getIndex() {
        return ResultHelper.success(rankService.getOnlineUserList(), "成功获取在线用户列表");
    }

    @ConvertTime
    @GetMapping("/online/{userId}")
    public ResultVO<UserStatusDTO> isOnline(@PathVariable Long userId) {
        return ResultHelper.success(recordService.isOnlineByUserId(userId), "成功获取用户在线状态");
    }

    @GetMapping("/time/{userId}")
    public ResultVO<RecordDTO> getTime(@PathVariable Long userId) {
        return ResultHelper.success(recordService.getUserStatus(userId), "成功获取用户在线状态");
    }

    @GetMapping("/term/{userId}")
    public ResultVO<List<String>> getTerm(@PathVariable Long userId) {
        return ResultHelper.success(recordService.getTerm(userId));
    }

    @GetMapping("/export")
    public void exportRank(
            @RequestParam(value = "term", required = false) String term,
            @RequestParam(value = "week", required = false) Integer week,
            HttpServletResponse resp
    ) throws IOException {
        rankService.dowRank(term, week, resp);
    }

    @GetMapping("/export/term")
    public void exportRank1(
            @RequestParam(value = "term", required = false) String term,
            @RequestParam("start_week") Integer startWeek,
            @RequestParam("end_week") Integer endWeek,
            HttpServletResponse resp
    ) throws IOException {
        rankService.getTermRankWithWeeklyStats(term, startWeek, endWeek, resp);
    }
}
