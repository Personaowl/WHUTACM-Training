package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.service.TaskCenter;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/system/tasks")
public class AdminTaskController {
    private final TaskCenter center;

    public AdminTaskController(TaskCenter center) { this.center = center; }

    @GetMapping
    public ApiResponse<List<TaskCenter.Task>> list() {
        UserContext.requireSuperAdmin();
        return ApiResponse.ok(center.list());
    }

    @PostMapping("/{key}/run")
    public ApiResponse<Void> run(@PathVariable String key) {
        UserContext.requireSuperAdmin();
        center.trigger(key);
        return ApiResponse.ok();
    }
}
