package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.service.SystemMonitor;
import com.whut.training.service.SystemHistory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminSystemController {
    private final SystemMonitor monitor;
    private final SystemHistory history;

    public AdminSystemController(SystemMonitor monitor, SystemHistory history) {
        this.monitor = monitor;
        this.history = history;
    }

    @GetMapping("/api/admin/system")
    public ApiResponse<SystemMonitor.Snapshot> snapshot() {
        requireSuperAdmin();
        return ApiResponse.ok(monitor.snapshot());
    }

    @GetMapping("/api/admin/system/history")
    public ApiResponse<SystemHistory.Series> history(@RequestParam(defaultValue = "24h") String range) {
        requireSuperAdmin();
        return ApiResponse.ok(history.read(range));
    }

    private void requireSuperAdmin() {
        var user = UserContext.getCurrentUser();
        if (user == null) throw new BusinessException(401, "请先登录");
        if (user.getRole() != UserRole.SUPER_ADMIN) throw new BusinessException(403, "需要超级管理员权限");
    }
}
