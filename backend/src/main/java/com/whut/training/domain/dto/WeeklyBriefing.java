package com.whut.training.domain.dto;

import com.whut.training.domain.enums.MemberType;

import java.util.List;
import java.util.stream.IntStream;

/** Public-safe snapshot. Never send the admin report itself to a message broker. */
public record WeeklyBriefing(String type, String reportKey, String weekStart, String weekEnd,
                             int members, int completed, int exempt, int incomplete, List<Day> days) {
    public record Day(String date, int completed, int viaMakeup) {}

    public static WeeklyBriefing from(WeeklyTrainingReport report) {
        var active = report.members().stream()
                .filter(m -> MemberType.ACTIVE_TEAM.name().equals(m.memberType())).toList();
        int completed = 0;
        int exempt = 0;
        int incomplete = 0;
        int[] daily = new int[7];
        int[] makeup = new int[7];
        for (var member : active) {
            switch (member.effectiveStatus()) {
                case "COMPLETED" -> completed++;
                case "EXEMPT" -> exempt++;
                case "INCOMPLETE" -> incomplete++;
                default -> throw new IllegalStateException("Expected a completed training week");
            }
            for (int i = 0; i < 7; i++) {
                var day = member.days().get(i);
                if (day.completed()) daily[i]++;
                if ("MAKEUP".equals(day.status())) makeup[i]++;
            }
        }
        var monday = java.time.LocalDate.parse(report.weekStart());
        var days = IntStream.range(0, 7)
                .mapToObj(i -> new Day(monday.plusDays(i).toString(), daily[i], makeup[i])).toList();
        return new WeeklyBriefing("weekly-training.v1", "weekly-training:" + monday,
                report.weekStart(), report.weekEnd(), active.size(), completed, exempt, incomplete, days);
    }
}
