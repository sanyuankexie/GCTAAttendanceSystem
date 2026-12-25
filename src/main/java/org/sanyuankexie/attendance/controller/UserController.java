package org.sanyuankexie.attendance.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.sanyuankexie.attendance.common.DTO.ComplaintRequest;
import org.sanyuankexie.attendance.common.DTO.LoginRequest;
import org.sanyuankexie.attendance.common.DTO.ModifyTimeRequest;
import org.sanyuankexie.attendance.common.DTO.RankDTO;
import org.sanyuankexie.attendance.common.DTO.SignInRequest;
import org.sanyuankexie.attendance.common.DTO.SignOutRequest;
import org.sanyuankexie.attendance.common.api.ResultVO;
import org.sanyuankexie.attendance.common.aspect.annotation.ConvertTime;
import org.sanyuankexie.attendance.common.helper.ResultHelper;
import org.sanyuankexie.attendance.model.User;
import org.sanyuankexie.attendance.service.UserService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping(value = "/api/user")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @ConvertTime
    @PostMapping(value = "/signIn")
    public ResultVO<RankDTO> signIn(@Valid @RequestBody SignInRequest request) {
        return ResultHelper.success(userService.signIn(request.userId()), "签到成功");
    }

    @ConvertTime
    @PostMapping(value = "/signOut")
    public ResultVO<RankDTO> signOut(@Valid @RequestBody SignOutRequest request) {
        return ResultHelper.success(userService.signOut(request.userId()), "签退成功");
    }

    @PostMapping(value = "/complaint")
    public ResultVO<Void> complaint(@Valid @RequestBody ComplaintRequest request) {
        return ResultHelper.success(
                userService.complaint(request.targetUserId(), request.operatorUserId()),
                "举报成功"
        );
    }

    @ConvertTime
    @PostMapping(value = "/modify")
    public ResultVO<RankDTO> modifyTime(@Valid @RequestBody ModifyTimeRequest request) {
        return ResultHelper.success(userService.modifyTime(
                request.operation(),
                request.userId(),
                request.time(),
                request.token(),
                request.week()
        ));
    }

    @PostMapping("/import")
    public ResultVO<Map<String, Object>> impUser(
            @RequestPart("user") MultipartFile file,
            @RequestParam(value = "password", required = false) String password
    ) {
        return ResultHelper.success(userService.importUser(file));
    }

    @PostMapping("/addSingleUser")
    public ResultVO<Map<String, Object>> addUser(
            @ModelAttribute @Valid User user,
            @RequestParam(value = "password", required = false) String password
    ) {
        return ResultHelper.success(userService.addSingleUser(user));
    }

    @DeleteMapping("/delete")
    public ResultVO<Map<String, Object>> deleteUser(
            @RequestParam("ids") String ids,
            @RequestParam(value = "password", required = false) String password
    ) {
        return ResultHelper.success(userService.deleteUser(ids));
    }

    @GetMapping("/export")
    public void exportUsers(
            HttpServletResponse response,
            @RequestParam(value = "password", required = false) String password,
            @RequestParam(value = "grade", required = false) String grade
    ) throws IOException {
        userService.exportUsersToCsv(response, grade);
    }

    @PostMapping("/login")
    public ResultVO<String> login(@Valid @RequestBody LoginRequest request) {
        return ResultHelper.success(userService.login(request.id(), request.password()));
    }
}
