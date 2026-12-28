package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.service.ContestArchiveJob;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/contests/sync")
public class AdminContestSyncController {
    private final ContestArchiveJob job;

    public AdminContestSyncController(ContestArchiveJob job) {
        this.job = job;
    }

    @PostMapping
    public ApiResponse<ContestArchiveJob.Status> sync() {
        requireAdmin();
        return ApiResponse.ok(job.syncNow());
    }

    @GetMapping
    public ApiResponse<ContestArchiveJob.Status> status() {
        requireAdmin();
        return ApiResponse.ok(job.status());
    }

    private void requireAdmin() {
        var user = UserContext.getCurrentUser();
        if (user == null) throw new BusinessException(401, "请先登录");
        if (user.getRole() != UserRole.ADMIN && user.getRole() != UserRole.SUPER_ADMIN)
            throw new BusinessException(403, "需要管理员权限");
    }
}
