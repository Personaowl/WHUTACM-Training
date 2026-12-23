package com.whut.training.domain.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProblemListReviewRequest(
        @NotNull Boolean approve,
        @Size(max = 500) String note,
        @NotNull Long version
) {}
