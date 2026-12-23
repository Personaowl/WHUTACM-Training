package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.dto.ProblemListDetail;
import com.whut.training.domain.dto.ProblemListReviewRequest;
import com.whut.training.domain.dto.ProblemListSummary;
import com.whut.training.service.ProblemListUseCase;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/problem-lists")
public class AdminProblemListController {
    private final ProblemListUseCase lists;

    public AdminProblemListController(ProblemListUseCase lists) {
        this.lists = lists;
    }

    @GetMapping("/pending")
    public ApiResponse<List<ProblemListSummary>> pending() {
        return ApiResponse.ok(lists.pending(UserContext.getCurrentUser()));
    }

    @GetMapping("/{id}/preview")
    public ApiResponse<ProblemListDetail> preview(@PathVariable Long id) {
        return ApiResponse.ok(lists.preview(UserContext.getCurrentUser(), id));
    }

    @PostMapping("/{id}/review")
    public ApiResponse<Void> review(@PathVariable Long id, @Valid @RequestBody ProblemListReviewRequest request) {
        lists.review(UserContext.getCurrentUser(), id, request);
        return ApiResponse.ok();
    }
}
