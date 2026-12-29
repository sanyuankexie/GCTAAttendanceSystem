package org.sanyuankexie.attendance.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.sanyuankexie.attendance.common.api.ResultVO;
import org.sanyuankexie.attendance.service.AdminService;
import org.sanyuankexie.attendance.service.AdminService.Account;
import org.sanyuankexie.attendance.service.AdminQueries;
import org.sanyuankexie.attendance.service.AdminQueries.*;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static org.sanyuankexie.attendance.common.helper.ResultHelper.success;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {
    private final AdminService admins;
    private final AdminQueries queries;

    public record Create(@NotNull Long id, @NotNull Integer role, String dept, String password) {}
    public record Update(@NotNull Integer role, String dept, @NotNull Boolean enabled) {}
    public record Password(String oldPassword, String password) {}

    @GetMapping("/me")
    public ResultVO<Account> me() {
        return success(admins.me());
    }

    @GetMapping("/accounts")
    public ResultVO<List<Account>> accounts() {
        return success(admins.accounts());
    }

    @PostMapping("/accounts")
    public ResultVO<Void> create(@Valid @RequestBody Create body) {
        admins.create(body.id(), body.role(), body.dept(), body.password());
        return success(null);
    }

    @PutMapping("/accounts/{id}")
    public ResultVO<Void> update(@PathVariable long id, @Valid @RequestBody Update body) {
        admins.update(id, body.role(), body.dept(), body.enabled());
        return success(null);
    }

    @DeleteMapping("/accounts/{id}")
    public ResultVO<Void> delete(@PathVariable long id) {
        admins.delete(id);
        return success(null);
    }

    @PutMapping("/accounts/{id}/password")
    public ResultVO<Void> reset(@PathVariable long id, @RequestBody Password body) {
        admins.resetPassword(id, body.password());
        return success(null);
    }

    @PutMapping("/password")
    public ResultVO<Void> change(@RequestBody Password body) {
        admins.changePassword(body.oldPassword(), body.password());
        return success(null);
    }

    @GetMapping("/logs")
    public ResultVO<Page<Log>> logs(@RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return success(queries.logs(page, size));
    }

    @GetMapping("/members")
    public ResultVO<Page<Member>> members(@ModelAttribute Filters filters,
                                          @RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        return success(queries.members(filters, page, size));
    }
}
