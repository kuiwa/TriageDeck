package com.triagedeck.invest.api;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.AdminUserService;
import com.triagedeck.platform.security.RequirePermission;

@RestController
@RequestMapping("/api/invest/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    @RequirePermission(obj = "invest", act = "manage_users")
    public List<InvestViews.AdminUserView> list() {
        return adminUserService.listUsers();
    }

    @PostMapping
    @RequirePermission(obj = "invest", act = "manage_users")
    public InvestViews.AdminCreateUserView create(@RequestBody InvestRequests.AdminCreateUserRequest request) {
        return adminUserService.createUser(request);
    }

    @PostMapping("/{id}/disable")
    @RequirePermission(obj = "invest", act = "manage_users")
    public void disable(@PathVariable String id) {
        adminUserService.disableUser(id);
    }

    @PostMapping("/{id}/reset-password")
    @RequirePermission(obj = "invest", act = "manage_users")
    public InvestViews.AdminResetPasswordView resetPassword(@PathVariable String id) {
        return adminUserService.resetPassword(id);
    }
}
