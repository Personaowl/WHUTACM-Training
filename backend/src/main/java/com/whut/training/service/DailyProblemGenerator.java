package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.entity.CfProblem;
import com.whut.training.domain.entity.DailyProblem;
import com.whut.training.domain.entity.DailyProblemSlot;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.repository.ProblemCatalogRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** All automatic generation and explicit redraws share one lock on the single backend instance. */
@Service
public class DailyProblemGenerator {
    private final DailyProblemRepository dailyProblemRepository;
    private final ProblemCatalogRepository catalogRepository;
    private final ProblemPoolService problemPoolService;
    private final TimeProvider timeProvider;
    private final Object generationLock = new Object();
    private final int defaultMinRating;
    private final int defaultMaxRating;
    private final int noRepeatDays;
    private final List<SlotRange> slotRanges;

    private record SlotRange(String name, int min, int max) {}

    public DailyProblemGenerator(
            DailyProblemRepository dailyProblemRepository,
            ProblemCatalogRepository catalogRepository,
            ProblemPoolService problemPoolService,
            TimeProvider timeProvider,
            @Value("${app.daily-problem.min-rating:1200}") int defaultMinRating,
            @Value("${app.daily-problem.max-rating:2000}") int defaultMaxRating,
            @Value("${app.daily-problem.no-repeat-days:90}") int noRepeatDays,
            @Value("${app.daily-problem.easy-min-rating:800}") int easyMinRating,
            @Value("${app.daily-problem.easy-max-rating:1400}") int easyMaxRating,
            @Value("${app.daily-problem.mid-min-rating:1500}") int midMinRating,
            @Value("${app.daily-problem.mid-max-rating:1900}") int midMaxRating,
            @Value("${app.daily-problem.hard-min-rating:2000}") int hardMinRating,
            @Value("${app.daily-problem.hard-max-rating:2500}") int hardMaxRating
    ) {
        this.dailyProblemRepository = dailyProblemRepository;
        this.catalogRepository = catalogRepository;
        this.problemPoolService = problemPoolService;
        this.timeProvider = timeProvider;
        this.defaultMinRating = defaultMinRating;
        this.defaultMaxRating = defaultMaxRating;
        this.noRepeatDays = noRepeatDays;
        this.slotRanges = List.of(new SlotRange("easy", easyMinRating, easyMaxRating),
                new SlotRange("mid", midMinRating, midMaxRating), new SlotRange("hard", hardMinRating, hardMaxRating));
    }

    /**
     * 定时生成今日题。
     */
    public int generateDailyProblemByScheduler() {
        var published = publishToday(timeProvider.today(), "scheduler");
        return (int) slotRanges.stream().filter(range -> published.stream()
                .noneMatch(slot -> range.name().equalsIgnoreCase(slot.slot()))).count();
    }

    public List<DailyProblemSlot> todayProblems(LocalDate today) {
        return publishToday(today, "api");
    }

    private List<DailyProblemSlot> publishToday(LocalDate today, String source) {
        synchronized (generationLock) {
            var slots = ensureDailySlots(today, source);
            if (!slots.isEmpty()) return slots;
            return List.of(asSlot(ensureDailyProblem(today, false, source)));
        }
    }

    /** Historical reads, including recovered jobs, must never create or replace problems. */
    public List<DailyProblemSlot> publishedProblems(LocalDate date) {
        var slots = dailyProblemRepository.findCurrentDailySlotsByDate(date);
        if (!slots.isEmpty()) return slots;
        return dailyProblemRepository.findDailyByDate(date).map(DailyProblemGenerator::asSlot).stream().toList();
    }

    private static DailyProblemSlot asSlot(DailyProblem p) {
        return new DailyProblemSlot(p.id(), p.date(), "daily", p.problemKey(), p.contestId(),
                p.problemIndex(), p.name(), p.rating(), p.tags(), p.sourceUrl(), false);
    }

    public DailyProblemSlot regenerateLegacyToday() {
        return asSlot(ensureDailyProblem(timeProvider.today(), true, "admin"));
    }

    public DailyProblemSlot redraw(LocalDate date, String slot) {
        SlotRange range = slotRanges.stream().filter(r -> r.name().equalsIgnoreCase(slot))
                .findFirst().orElseThrow(() -> new BusinessException(400, "invalid slot"));
        LocalDate target = date == null ? timeProvider.today() : date;
        synchronized (generationLock) {
            problemPoolService.ensureAvailable();
            CfProblem picked = pickSlotProblem(target, range)
                    .orElseThrow(() -> new BusinessException(503, "no available problem for " + range.name()));
            return dailyProblemRepository.replaceDailySlot(target, range.name(), picked, "admin-redraw");
        }
    }

    /**
     * 确保某一天存在每日题。
     *
     * @param date            日期。
     * @param forceRegenerate 是否强制重建。
     * @param generatedBy     生成来源。
     * @return 每日题记录。
     */
    private DailyProblem ensureDailyProblem(LocalDate date, boolean forceRegenerate, String generatedBy) {
        synchronized (generationLock) {
            if (!forceRegenerate) {
                Optional<DailyProblem> existing = dailyProblemRepository.findDailyByDate(date);
                if (existing.isPresent()) {
                    return existing.get();
                }
            }

            problemPoolService.ensureAvailable();
            LocalDate noRepeatAfterDate = date.minusDays(Math.max(1, noRepeatDays));
            CfProblem problem = catalogRepository
                    .findLegacyDailyCandidate(defaultMinRating, defaultMaxRating, noRepeatAfterDate)
                    .or(() -> catalogRepository.findLegacyDailyCandidate(defaultMinRating, defaultMaxRating, null))
                    .orElseThrow(() -> new BusinessException(503, "暂无符合条件的每日题"));
            if (forceRegenerate) return dailyProblemRepository.replaceDailyProblem(date, problem, generatedBy);
            return dailyProblemRepository.insertDailyProblem(date, problem, generatedBy);
        }
    }

    /**
     * 只生成缺失的题位；上线当天保留已发布题目及打卡记录。
     */
    public List<DailyProblemSlot> ensureDailySlots(LocalDate date, String generatedBy) {
        synchronized (generationLock) {
            var existing = dailyProblemRepository.findCurrentDailySlotsByDate(date);
            var missing = slotRanges.stream().filter(range -> existing.stream()
                    .noneMatch(slot -> !slot.isRedrawn() && range.name().equalsIgnoreCase(slot.slot()))).toList();
            if (missing.isEmpty()) return existing;
            problemPoolService.ensureAvailable();
            for (SlotRange range : missing) {
                pickSlotProblem(date, range).ifPresent(problem ->
                        dailyProblemRepository.insertDailySlot(date, range.name(), problem, generatedBy));
            }
            return dailyProblemRepository.findCurrentDailySlotsByDate(date);
        }
    }

    private Optional<CfProblem> pickSlotProblem(LocalDate date, SlotRange range) {
        LocalDate cutoff = date.minusDays(Math.max(1, noRepeatDays));
        return pickSlotCandidate(date, range, cutoff).or(() -> pickSlotCandidate(date, range, null));
    }

    private Optional<CfProblem> pickSlotCandidate(LocalDate date, SlotRange range, LocalDate cutoff) {
        return "hard".equals(range.name())
                ? catalogRepository.findDailySlotCandidate(range.min(), range.max(), date, cutoff)
                : catalogRepository.findDailySlotCandidateByRating(range.min(), range.max(), date, cutoff);
    }
}
