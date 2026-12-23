package com.whut.training.domain.dto;

/** 题单列表摘要。 */
public record ProblemListSummary(
        Long id,
        String name,
        String description,
        Long ownerUserId,
        String ownerUsername,
        String ownerDisplayName,
        boolean shared,
        boolean archived,
        boolean official,
        boolean favorite,
        int completedCount,
        int problemCount,
        boolean owner,
        String createdAt,
        String updatedAt,
        String reviewStatus,
        String reviewNote,
        long reviewVersion
) {
}
