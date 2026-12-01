package com.whut.training.domain.dto;

import java.util.List;
import java.util.Map;

public record TeamTrainingResources(Standings standings, Map<String, String> memberNames,
                                    List<Editorial> editorials, boolean syncConfigured) {
    public record Standings(long syncedAtSeconds, List<Problem> problems, List<Row> rows) {}
    public record Problem(String index, String name) {}
    public enum ParticipantType { CONTESTANT, OUT_OF_COMPETITION, VIRTUAL }

    public record Row(Integer rank, double points, List<String> handles, List<Double> problemPoints,
                      ParticipantType participantType) {
        public Row {
            // Snapshots from before participation types only contained official contestants.
            if (participantType == null) participantType = ParticipantType.CONTESTANT;
        }

        public boolean official() {
            return participantType == ParticipantType.CONTESTANT;
        }
    }

    public record SyncResult(int officialRows, int unofficialRows) {}
    public record Editorial(long id, String fileName, int sizeBytes, long uploadedAtSeconds,
                            String uploader, boolean canRemove) {}
}
