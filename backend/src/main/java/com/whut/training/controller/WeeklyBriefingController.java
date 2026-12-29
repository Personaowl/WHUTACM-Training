package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.dto.WeeklyBriefing;
import com.whut.training.service.WeeklyBriefingPublisher;
import com.whut.training.service.WeeklyTrainingService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin/system/weekly-briefing")
public class WeeklyBriefingController {
    private final WeeklyTrainingService weekly;
    private final WeeklyBriefingPublisher publisher;

    public WeeklyBriefingController(WeeklyTrainingService weekly, WeeklyBriefingPublisher publisher) {
        this.weekly = weekly;
        this.publisher = publisher;
    }

    public record Preview(boolean queueEnabled, WeeklyBriefing report) {}

    @GetMapping
    public ApiResponse<Preview> preview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) {
        UserContext.requireSuperAdmin();
        return ApiResponse.ok(new Preview(publisher.enabled(), weekly.briefing(week)));
    }

    @PostMapping
    public ApiResponse<WeeklyBriefingPublisher.Receipt> publish(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) {
        UserContext.requireSuperAdmin();
        return ApiResponse.ok(publisher.publish(weekly.briefing(week)));
    }
}
