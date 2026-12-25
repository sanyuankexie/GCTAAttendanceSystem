package org.sanyuankexie.attendance.controller;

import jakarta.validation.Valid;
import org.sanyuankexie.attendance.common.DTO.AppealDealDTO;
import org.sanyuankexie.attendance.common.DTO.AppealQueryDTO;
import org.sanyuankexie.attendance.common.api.ResultVO;
import org.sanyuankexie.attendance.common.helper.PageResultHelper;
import org.sanyuankexie.attendance.common.helper.ResultHelper;
import org.sanyuankexie.attendance.model.AppealRecord;
import org.sanyuankexie.attendance.model.AppealRequest;
import org.sanyuankexie.attendance.service.AppealService;
import org.sanyuankexie.attendance.service.MinioService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping(value = "/api/appeal")
public class AppealController {

    private final AppealService appealService;
    private final MinioService minioService;

    public AppealController(AppealService appealService, MinioService minioService) {
        this.appealService = appealService;
        this.minioService = minioService;
    }

    @PostMapping(value = "/uploadImage")
    public ResultVO<List<String>> uploadImage(@RequestParam("images") MultipartFile[] images) throws Exception {
        return ResultHelper.success(minioService.uploadImages(images), "上传成功");
    }

    @PostMapping(value = "/uploadAppeal")
    public ResultVO<String> uploadAppeal(@Valid @RequestBody AppealRequest appealInfo) {
        return ResultHelper.success(appealService.uploadAppeal(appealInfo), "上传成功");
    }

    @GetMapping(value = "/getAppeal")
    public ResultVO<PageResultHelper<AppealRecord>> getAppeal(@ModelAttribute @Valid AppealQueryDTO dto) {
        return ResultHelper.success(appealService.getAppealList(dto), "获取成功");
    }

    @PostMapping(value = "/dealAppeal")
    public ResultVO<String> dealAppeal(@Valid @RequestBody AppealDealDTO appealDealDTO) {
        return ResultHelper.success(appealService.dealAppeal(appealDealDTO), "处理完成");
    }
}
