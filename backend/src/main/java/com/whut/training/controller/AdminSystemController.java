package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.service.SystemMonitor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminSystemController {
    private final SystemMonitor monitor;

    public AdminSystemController(SystemMonitor monitor) {
        this.monitor = monitor;
    }

    @GetMapping("/api/admin/system")
    public ApiResponse<SystemMonitor.Snapshot> snapshot() {
        var user = UserContext.getCurrentUser();
        if (user == null) throw new BusinessException(401, "请先登录");
        if (user.getRole() != UserRole.SUPER_ADMIN) throw new BusinessException(403, "需要超级管理员权限");
        return ApiResponse.ok(monitor.snapshot());
    }
}
