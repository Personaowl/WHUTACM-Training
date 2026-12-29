package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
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
        UserContext.requireAdmin();
        return ApiResponse.ok(job.syncNow());
    }

    @GetMapping
    public ApiResponse<ContestArchiveJob.Status> status() {
        UserContext.requireAdmin();
        return ApiResponse.ok(job.status());
    }
}
