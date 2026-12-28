package com.whut.training.service;

import com.whut.training.domain.dto.ContestArchive.*;
import com.whut.training.domain.dto.UpcomingContestItem;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.ContestArchiveRepository;
import com.whut.training.repository.UpsolvePlanRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

@Service
public class ContestArchiveService {
    private final ContestArchiveRepository archive;
    private final UpsolvePlanRepository plans;

    public ContestArchiveService(ContestArchiveRepository archive, UpsolvePlanRepository plans) {
        this.archive = archive;
        this.plans = plans;
    }

    public List<UpcomingContestItem> ended() {
        return archive.ended(Instant.now().getEpochSecond());
    }

    public Detail detail(String platform, String id, long userId) {
        var data = archive.find(platform, id, Instant.now().getEpochSecond())
                .orElseThrow(() -> new BusinessException(404, "比赛不存在或已超出近两周范围"));
        var problems = data.problems() == null ? List.<Problem>of() : data.problems();
        var links = problems.stream().map(p -> UpsolveProblemLink.normalize(p.link())).toList();
        var states = plans.statuses(userId, links);
        var byIndex = new HashMap<String, Boolean>();
        for (int i = 0; i < links.size(); i++) {
            if (states.containsKey(links.get(i))) byIndex.put(problems.get(i).index(), states.get(links.get(i)));
        }

        // Recheck bindings on read: removed or changed handles no longer identify a member.
        var members = new TreeMap<String, Member>(String.CASE_INSENSITIVE_ORDER);
        String myHandle = null;
        for (var member : archive.members(platform)) {
            if (member.handle().isBlank()) continue;
            members.putIfAbsent(member.handle(), member);
            if (member.id() == userId) myHandle = member.handle();
        }
        var rows = new ArrayList<Row>();
        if (data.results() != null) {
            for (var score : data.results()) {
                var member = members.get(score.handle());
                if (member == null) continue;
                var name = member.name();
                rows.add(new Row(member.id(), name == null || name.isBlank() || name.contains("@")
                        ? member.handle() : name, score));
            }
            rows.sort(Comparator.comparingInt(row -> row.score().rank()));
        }
        return new Detail(problems, byIndex, rows, data.results() != null, myHandle);
    }
}
