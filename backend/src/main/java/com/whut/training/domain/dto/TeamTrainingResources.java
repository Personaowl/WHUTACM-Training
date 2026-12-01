package com.whut.training.domain.dto;

import java.util.List;
import java.util.Map;

public record TeamTrainingResources(Standings standings, IcpcStatus icpcStatus, Map<String, String> memberNames,
                                    Practice practice, List<Editorial> editorials, boolean syncConfigured) {
    public enum IcpcStatus { NOT_SYNCED, RESYNC_REQUIRED, NOT_ICPC, INCOMPLETE, AVAILABLE }

    public enum PracticeStatus { NOT_SYNCED, COMPLETE, PARTIAL, UNAVAILABLE }

    public record Practice(PracticeStatus status, Map<String, List<String>> solvedByHandle) {
        public static Practice empty(PracticeStatus status) {
            return new Practice(status, Map.of());
        }
    }

    public record Standings(long syncedAtSeconds, List<Problem> problems, List<Row> rows, String contestType,
                            Boolean frozen, Long endTimeSeconds) {
        public IcpcStatus icpcStatus() {
            if (contestType == null) return IcpcStatus.RESYNC_REQUIRED;
            if (!"ICPC".equals(contestType)) return IcpcStatus.NOT_ICPC;
            if (!Boolean.FALSE.equals(frozen) || !rows.stream().allMatch(row -> row.hasIcpcDetails(problems.size()))) {
                return IcpcStatus.INCOMPLETE;
            }
            return IcpcStatus.AVAILABLE;
        }
    }

    public record Problem(String index, String name) {}
    public record ProblemResult(Integer rejectedAttempts, Integer bestSubmissionTimeSeconds, boolean finalResult) {}
    public enum ParticipantType { CONTESTANT, OUT_OF_COMPETITION, VIRTUAL }

    public record Row(Integer rank, double points, List<String> handles, List<Double> problemPoints,
                      ParticipantType participantType, Integer penalty, List<ProblemResult> problemResults) {
        public Row {
            // Snapshots from before participation types only contained official contestants.
            if (participantType == null) participantType = ParticipantType.CONTESTANT;
        }

        private boolean hasIcpcDetails(int problemCount) {
            if (penalty == null || penalty < 0 || problemResults == null
                    || problemResults.size() != problemCount || problemPoints.size() != problemCount) return false;
            int solved = 0;
            for (int index = 0; index < problemCount; index++) {
                double score = problemPoints.get(index);
                var result = problemResults.get(index);
                if (!result.finalResult() || result.rejectedAttempts() == null || result.rejectedAttempts() < 0) return false;
                if (score == 1) {
                    if (result.bestSubmissionTimeSeconds() == null || result.bestSubmissionTimeSeconds() < 0) return false;
                    solved++;
                } else if (score != 0) return false;
            }
            return points == solved;
        }
    }

    public record SyncResult(int matchedRows, PracticeStatus practiceStatus) {}
    public record Editorial(long id, String fileName, int sizeBytes, long uploadedAtSeconds,
                            String uploader, boolean canRemove) {}
}
