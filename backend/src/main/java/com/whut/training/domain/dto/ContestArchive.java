package com.whut.training.domain.dto;

import java.util.List;
import java.util.Map;

public final class ContestArchive {
    private ContestArchive() {}

    public record Problem(String index, String title, String link, Integer rating, Double maxPoints) {}
    public record Score(String handle, int rank, Double points, Integer penalty, List<Double> scores,
                        Integer performance, Integer oldRating, Integer newRating,
                        List<TeamTrainingResources.ProblemResult> problemResults) {}
    public record Snapshot(List<Problem> problems, List<Score> results) {}
    public record Member(long id, String name, String handle) {}
    public record Row(long userId, String name, Score score) {}
    public record Detail(List<Problem> problems, Map<String, Boolean> plans, List<Row> rows,
                         boolean standingsReady, String myHandle) {}
}
