package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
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
        UserContext.requireSuperAdmin();
        return ApiResponse.ok(monitor.snapshot());
    }

    @GetMapping("/api/admin/system/history")
    public ApiResponse<SystemHistory.Series> history(@RequestParam(defaultValue = "24h") String range) {
        UserContext.requireSuperAdmin();
        return ApiResponse.ok(history.read(range));
    }
}
