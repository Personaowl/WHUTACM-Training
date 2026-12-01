package com.whut.training.domain.dto;

import java.util.List;

public record TeamTrainingResources(Standings standings, List<Editorial> editorials, boolean syncConfigured) {
    public record Standings(long syncedAtSeconds, List<Problem> problems, List<Row> rows) {}
    public record Problem(String index, String name) {}
    public record Row(int rank, double points, List<String> handles, List<Double> problemPoints) {}
    public record Editorial(long id, String fileName, int sizeBytes, long uploadedAtSeconds,
                            String uploader, boolean canRemove) {}
}
