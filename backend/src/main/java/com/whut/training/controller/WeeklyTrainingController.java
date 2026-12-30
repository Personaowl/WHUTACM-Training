package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.dto.WeeklyTrainingReport;
import com.whut.training.service.WeeklyTrainingService;
import com.whut.training.service.WeeklyReviewService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class WeeklyTrainingController {
    private final WeeklyTrainingService service;

    private final WeeklyReviewService reviews;

    public WeeklyTrainingController(WeeklyTrainingService service, WeeklyReviewService reviews) {
        this.service = service;
        this.reviews = reviews;
    }

    @GetMapping("/weekly-training/me/review")
    public ApiResponse<WeeklyReviewService.Review> review(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) {
        return ApiResponse.ok(reviews.read(UserContext.getCurrentUser(), service.checkedWeek(week)));
    }

    @GetMapping("/weekly-training/me")
    public ApiResponse<WeeklyTrainingReport> personal(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) {
        return ApiResponse.ok(service.personal(UserContext.getCurrentUser(), week));
    }

    @PostMapping("/weekly-training/me/explanation")
    public ApiResponse<WeeklyTrainingReport> explain(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week,
            @Valid @RequestBody WeeklyTrainingReport.ExplanationRequest request) {
        return ApiResponse.ok(service.explain(UserContext.getCurrentUser(), week, request));
    }

    @GetMapping("/admin/weekly-training/poster")
    public ApiResponse<Map<Long, WeeklyReviewService.PosterStats>> poster(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week,
            @RequestParam(defaultValue = "false") boolean activeOnly) {
        LocalDate monday = service.checkedWeek(week);
        var ids = service.posterMembers(UserContext.getCurrentUser(), monday, activeOnly);
        return ApiResponse.ok(reviews.poster(monday, ids));
    }

    @GetMapping("/admin/weekly-training")
    public ApiResponse<WeeklyTrainingReport> dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) {
        return ApiResponse.ok(service.dashboard(UserContext.getCurrentUser(), week));
    }

    @PostMapping("/admin/weekly-training/{userId}/review")
    public ApiResponse<WeeklyTrainingReport> review(@PathVariable Long userId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week,
            @Valid @RequestBody WeeklyTrainingReport.ReviewRequest request) {
        return ApiResponse.ok(service.review(UserContext.getCurrentUser(), week, userId, request));
    }
}
