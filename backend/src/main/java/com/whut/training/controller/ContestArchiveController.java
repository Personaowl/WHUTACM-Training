package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.dto.ContestArchive.Detail;
import com.whut.training.domain.dto.UpcomingContestItem;
import com.whut.training.exception.BusinessException;
import com.whut.training.service.ContestArchiveService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/contests/ended")
public class ContestArchiveController {
    private final ContestArchiveService service;

    public ContestArchiveController(ContestArchiveService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<UpcomingContestItem>> ended() {
        return ApiResponse.ok(service.ended());
    }

    @GetMapping("/{platform}/{id}")
    public ApiResponse<Detail> detail(@PathVariable String platform, @PathVariable String id) {
        var user = UserContext.getCurrentUser();
        if (user == null || user.getId() == null) throw new BusinessException(401, "请先登录");
        return ApiResponse.ok(service.detail(platform, id, user.getId()));
    }
}
