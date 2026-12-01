package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.dto.TeamTrainingContest;
import com.whut.training.service.TeamTrainingContestService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/team-training-contests")
public class TeamTrainingContestController {
    private final TeamTrainingContestService service;

    public TeamTrainingContestController(TeamTrainingContestService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<TeamTrainingContest.Page> list(@RequestParam(defaultValue = "1") int page) {
        return ApiResponse.ok(service.list(UserContext.getCurrentUser(), page));
    }

    @PostMapping
    public ApiResponse<Void> create(@Valid @RequestBody TeamTrainingContest.Draft draft) {
        service.save(UserContext.getCurrentUser(), null, draft);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable long id, @Valid @RequestBody TeamTrainingContest.Draft draft) {
        service.save(UserContext.getCurrentUser(), id, draft);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id) {
        service.delete(UserContext.getCurrentUser(), id);
        return ApiResponse.ok();
    }
}
