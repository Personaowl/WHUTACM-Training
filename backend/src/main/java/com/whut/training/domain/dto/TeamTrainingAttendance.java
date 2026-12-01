package com.whut.training.domain.dto;

import java.util.List;

public record TeamTrainingAttendance(Long syncedAtSeconds, List<Entry> members) {
    public enum Status { COMPLETED, NO_POINTS, UNOFFICIAL, NO_RECORD, NOT_SYNCED, NOT_COVERED, NOT_BOUND }

    public record Entry(long userId, String name, String realName, String handle, Status status,
                        Integer rank, Double points, Integer scoringProblems) {}
}
