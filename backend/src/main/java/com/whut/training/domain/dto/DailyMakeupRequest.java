package com.whut.training.domain.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDate;

public record DailyMakeupRequest(@NotNull LocalDate date, @NotBlank @Size(max = 64) String problemKey,
                                 @NotNull @Positive Long submissionId) {}
