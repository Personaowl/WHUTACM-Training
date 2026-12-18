package com.whut.training.service.impl;

import com.whut.training.aspect.annotation.ServiceLog;
import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.*;
import com.whut.training.domain.entity.CfProblem;
import com.whut.training.domain.entity.DailyProblem;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.repository.ProblemCatalogRepository;
import com.whut.training.service.ProblemPoolService;
import com.whut.training.service.CodeforcesApiService;
import com.whut.training.service.DailyProblemService;
import com.whut.training.service.DailyCheckInRecorder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 每日题生成、重抽和提交校验。
 *
 * <p>使用共享本地题库生成每日题；记账仍通过独立的短事务服务执行。
 */
@Service
@ServiceLog
public class DailyProblemServiceImpl implements DailyProblemService {

    private static final Logger log = LoggerFactory.getLogger(DailyProblemServiceImpl.class);

    private final DailyProblemRepository dailyProblemRepository;
    private final ProblemCatalogRepository catalogRepository;
    private final ProblemPoolService problemPoolService;
    private final CodeforcesApiService codeforcesApiService;
    private final TimeProvider timeProvider;
    private final Object generationLock = new Object();
    private final DailyCheckInRecorder checkInRecorder;
    private final int defaultMinRating;
    private final int defaultMaxRating;
    private final int noRepeatDays;
    private final List<SlotRange> slotRanges;

    private record SlotRange(String name, int min, int max) {}

    public DailyProblemServiceImpl(
            DailyProblemRepository dailyProblemRepository,
            ProblemCatalogRepository catalogRepository,
            ProblemPoolService problemPoolService,
            CodeforcesApiService codeforcesApiService,
            TimeProvider timeProvider,
            DailyCheckInRecorder checkInRecorder,
            @Value("${app.daily-problem.min-rating:1200}") int defaultMinRating,
            @Value("${app.daily-problem.max-rating:2000}") int defaultMaxRating,
            @Value("${app.daily-problem.no-repeat-days:90}") int noRepeatDays,
            @Value("${app.daily-problem.easy-min-rating:800}") int easyMinRating,
            @Value("${app.daily-problem.easy-max-rating:1400}") int easyMaxRating,
            @Value("${app.daily-problem.mid-min-rating:1500}") int midMinRating,
            @Value("${app.daily-problem.mid-max-rating:1900}") int midMaxRating,
            @Value("${app.daily-problem.hard-min-rating:2000}") int hardMinRating,
            @Value("${app.daily-problem.hard-max-rating:3500}") int hardMaxRating
    ) {
        this.dailyProblemRepository = dailyProblemRepository;
        this.catalogRepository = catalogRepository;
        this.problemPoolService = problemPoolService;
        this.codeforcesApiService = codeforcesApiService;
        this.timeProvider = timeProvider;
        this.checkInRecorder = checkInRecorder;
        this.defaultMinRating = defaultMinRating;
        this.defaultMaxRating = defaultMaxRating;
        this.noRepeatDays = noRepeatDays;
        this.slotRanges = List.of(new SlotRange("easy", easyMinRating, easyMaxRating),
                new SlotRange("mid", midMinRating, midMaxRating), new SlotRange("hard", hardMinRating, hardMaxRating));
    }

    /**
     * 定时生成今日题。
     */
    @Scheduled(cron = "${app.daily-problem.cron:0 5 0 * * *}", zone = "${app.daily-problem.zone:Asia/Shanghai}")
    public void generateDailyProblemByScheduler() {
        LocalDate today = timeProvider.today();
        ensureDailyProblem(today, false, "scheduler");
        ensureDailySlots(today, "scheduler");
    }

    /**
     * 获取今日题与各题位的打卡状态。
     *
     * @param user 当前用户。
     * @return 今日题响应。
     */
    @Override
    public DailyProblemTodayResponse getToday(User user) {
        LocalDate today = timeProvider.today();
        ensureDailySlots(today, "api");

        List<com.whut.training.domain.entity.DailyProblemSlot> slots =
                dailyProblemRepository.findCurrentDailySlotsByDate(today);
        Optional<com.whut.training.domain.entity.UserDailyStatus> statusOptional =
                dailyProblemRepository.findUserDailyStatus(user.getId(), today);

        List<ProblemView> problems;
        if (slots != null && !slots.isEmpty()) {
            problems = slots.stream()
                    .filter(s -> !s.isRedrawn())
                    .map(s -> {
                        var slotStatus = dailyProblemRepository.findUserDailySlotStatus(
                                user.getId(),
                                s.date(),
                                s.problemKey()
                        );
                        // Daily score is the maximum score across every slot.  It must never be
                        // used to infer an individual slot's state: doing so couples Easy and
                        // Hard, and can mark a different slot as completed for legacy or
                        // regenerated daily records.  The slot-status table is the source of
                        // truth once slots exist.
                        boolean checkedIn = slotStatus.isPresent();
                        Integer score = slotStatus
                                .map(com.whut.training.domain.entity.UserDailyStatus::score)
                                .orElse(0);
                        return new ProblemView(
                                s.slot().toUpperCase(),
                                s.date().toString(),
                                s.problemKey(),
                                s.contestId(),
                                s.problemIndex(),
                                s.name(),
                                s.rating(),
                                s.tags(),
                                s.sourceUrl(),
                                checkedIn,
                                score
                        );
                    })
                    .toList();
        } else {
            // fallback to legacy single daily problem
            DailyProblem dailyProblem = ensureDailyProblem(today, false, "api");
            problems = List.of(toProblemView(
                    "DAILY",
                    dailyProblem,
                    statusOptional.isPresent(),
                    statusOptional.map(com.whut.training.domain.entity.UserDailyStatus::score).orElse(0)
            ));
        }

        return new DailyProblemTodayResponse(
                problems,
                statusOptional.isPresent(),
                statusOptional.map(com.whut.training.domain.entity.UserDailyStatus::score).orElse(0),
                today.toString(), user.getMemberType() == MemberType.ACTIVE_TEAM
        );
    }

    /**
     * 校验并保存今日题打卡。
     *
     * @param user         当前用户。
     * @param submissionId Codeforces 提交 ID。
     * @return 打卡结果。
     */
    @Override
    public CheckInResultResponse checkIn(User user, Long submissionId) {
        return checkIn(user, submissionId, timeProvider.today());
    }

    @Override
    public CheckInResultResponse checkIn(User user, Long submissionId, LocalDate targetDate) {
        String codeforcesHandle = requireCodeforcesHandle(user);
        LocalDate today = targetDate == null ? timeProvider.today() : targetDate;
        // Match the submission against active daily slots before the legacy fallback.
        ensureDailySlots(today, "api");

        List<com.whut.training.domain.entity.DailyProblemSlot> slots = dailyProblemRepository.findCurrentDailySlotsByDate(today);
        List<com.whut.training.domain.entity.DailyProblemSlot> activeSlots = slots == null
                ? List.of()
                : slots.stream()
                .filter(slot -> !slot.isRedrawn())
                .toList();

        // Fetch the submission once, then match it against both active slots locally.
        CodeforcesApiService.SubmissionStatus submissionStatus = codeforcesApiService
                .getSubmissionStatus(codeforcesHandle, submissionId)
                .orElseThrow(() -> new BusinessException(
                        400,
                        "未在该用户最近30条提交中找到此ID，请确认账号与提交编号（submissionId=" + submissionId + "）"
                ));
        com.whut.training.domain.entity.DailyProblemSlot matchedSlot = activeSlots.stream()
                .filter(slot -> sameProblem(submissionStatus, slot.contestId(), slot.problemIndex()))
                .findFirst()
                .orElse(null);

        // fallback to original single daily problem
        com.whut.training.domain.entity.DailyProblem single = activeSlots.isEmpty()
                ? ensureDailyProblem(today, false, "api")
                : null;
        if (matchedSlot == null && (single == null
                || !sameProblem(submissionStatus, single.contestId(), single.problemIndex()))) {
            throw new BusinessException(
                    400,
                    "提交不匹配今日题目，实际题目为 "
                            + submissionStatus.contestId() + submissionStatus.problemIndex()
            );
        }

        if (!"OK".equalsIgnoreCase(submissionStatus.verdict())) {
            throw new BusinessException(400, "submission is not accepted, verdict=" + submissionStatus.verdict());
        }

        final int newScore;
        if (matchedSlot != null) {
            newScore = matchedSlot.rating() == null ? 0 : matchedSlot.rating();
        } else if (single != null) {
            newScore = single.rating() == null ? 0 : single.rating();
        } else {
            newScore = 0;
        }

        String slot = matchedSlot == null ? "daily" : matchedSlot.slot();
        String problemKey = matchedSlot == null ? single.problemKey() : matchedSlot.problemKey();
        return checkInRecorder.record(user.getId(), today, slot, problemKey, submissionId,
                submissionStatus.verdict(), newScore);
    }

    @Override
    public CheckInResultResponse makeup(User user, DailyMakeupRequest request) {
        if (user.getMemberType() != MemberType.ACTIVE_TEAM) throw new BusinessException(403, "仅现役队员可补交");
        String handle = requireCodeforcesHandle(user);
        LocalDate date = request.date();
        LocalDate today = timeProvider.today();
        if (!date.isBefore(today) || date.isBefore(today.minusDays(29))) {
            throw new BusinessException(400, "只能补交近 30 天历史中的过往日期");
        }
        if (dailyProblemRepository.findUserDailySlotStatus(user.getId(), date, request.problemKey()).isPresent()) {
            throw new BusinessException(409, "该题已完成，无需重复补交");
        }
        // Only published problems are eligible. Never generate missing slots for a past day.
        var slots = dailyProblemRepository.findCurrentDailySlotsByDate(date);
        var slot = slots.stream().filter(s -> request.problemKey().equals(s.problemKey())).findFirst().orElse(null);
        var legacy = slots.isEmpty() ? dailyProblemRepository.findDailyByDate(date)
                .filter(p -> request.problemKey().equals(p.problemKey())).orElse(null) : null;
        if (slot == null && legacy == null) throw new BusinessException(400, "该日无此有效题目");
        var submission = codeforcesApiService.getMakeupSubmission(handle, request.submissionId())
                .orElseThrow(() -> new BusinessException(400, "本人最近 500 条 CF 提交中没有此 ID，请核对或重新提交"));
        if (!"OK".equalsIgnoreCase(submission.verdict()) || !sameProblem(submission,
                slot == null ? legacy.contestId() : slot.contestId(),
                slot == null ? legacy.problemIndex() : slot.problemIndex())) {
            throw new BusinessException(400, "请填写所选题目在本人 CF 账号上的 AC 提交 ID");
        }
        if (submission.creationTime() == null || submission.creationTime().isBefore(
                date.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant())
                || submission.creationTime().getEpochSecond() > timeProvider.nowEpochSecond()) {
            throw new BusinessException(400, "仅接受题目当日零点（北京时间）至今的提交");
        }
        return checkInRecorder.recordMakeup(user.getId(), handle, request);
    }

    /**
     * 获取近 30 天内的用户每日题历史，仅返回当前有效题位。
     *
     * @param user 当前用户。
     * @param days 查询天数，非正数取 30，正数最多 30；包含今天。
     * @return 历史列表。
     */
    @Override
    public List<DailyProblemHistoryItem> getHistory(User user, int days) {
        LocalDate today = timeProvider.today();
        ensureDailySlots(today, "history");
        int historyDays = days <= 0 ? 30 : Math.min(days, 30);
        LocalDate startDate = today.minusDays(historyDays - 1L);
        return dailyProblemRepository.findDailyHistoryForUser(user.getId(), startDate, today);
    }

    private String requireCodeforcesHandle(User user) {
        if (user == null || user.getCodeforcesHandle() == null || user.getCodeforcesHandle().isBlank()) {
            throw new BusinessException(400, "please bind your Codeforces account first");
        }
        return user.getCodeforcesHandle();
    }

    @Override
    public boolean ensureTodaySlots() {
        try {
            ensureDailySlots(timeProvider.today(), "api-home");
            return true;
        } catch (BusinessException ex) {
            if (ex.getCode() != 503) {
                throw ex;
            }
            log.debug("Problem pool is still initializing; home overview will be returned without daily slots");
            return false;
        }
    }

    /**
     * 管理员重生成今日题。
     *
     * @param adminUser 管理员用户。
     * @return 最新题视图。
     */
    @Override
    public ProblemView regenerateTodayByAdmin(User adminUser) {
        if (adminUser == null || (adminUser.getRole() != UserRole.ADMIN && adminUser.getRole() != UserRole.SUPER_ADMIN)) {
            throw new BusinessException(403, "admin role required");
        }
        DailyProblem dailyProblem = ensureDailyProblem(timeProvider.today(), true, "admin");
        return toProblemView("DAILY", dailyProblem);
    }

    @Override
    public ProblemView adminRedrawSlot(User adminUser, java.time.LocalDate date, String slot, boolean confirm) {
        if (adminUser == null || (adminUser.getRole() != UserRole.ADMIN && adminUser.getRole() != UserRole.SUPER_ADMIN)) {
            throw new BusinessException(403, "admin role required");
        }
        SlotRange range = slotRanges.stream().filter(r -> r.name().equalsIgnoreCase(slot))
                .findFirst().orElseThrow(() -> new BusinessException(400, "invalid slot"));
        LocalDate target = date == null ? timeProvider.today() : date;
        synchronized (generationLock) {
            problemPoolService.ensureAvailable();
            CfProblem picked = pickSlotProblem(target, range)
                    .orElseThrow(() -> new BusinessException(503, "no available problem for " + range.name()));
            var newSlot = dailyProblemRepository.replaceDailySlot(target, range.name(), picked, "admin-redraw");
            // confirm currently does not change backfill behavior; saved for future semantics
            return new ProblemView(
                    range.name().toUpperCase(Locale.ROOT),
                    newSlot.date().toString(),
                    newSlot.problemKey(),
                    newSlot.contestId(),
                    newSlot.problemIndex(),
                    newSlot.name(),
                    newSlot.rating(),
                    newSlot.tags(),
                    newSlot.sourceUrl()
            );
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
            } else {
                dailyProblemRepository.deleteDailyByDate(date);
            }

            problemPoolService.ensureAvailable();
            LocalDate noRepeatAfterDate = date.minusDays(Math.max(1, noRepeatDays));
            CfProblem problem = catalogRepository
                    .findRandomProblem(defaultMinRating, defaultMaxRating, noRepeatAfterDate)
                    .or(() -> catalogRepository.findRandomProblem(defaultMinRating, defaultMaxRating))
                    .orElseThrow(() -> new BusinessException(500, "failed to select daily problem"));
            return dailyProblemRepository.insertDailyProblem(date, problem, generatedBy);
        }
    }

    /**
     * 只生成缺失的题位；上线当天保留已发布题目及打卡记录。
     */
    private void ensureDailySlots(LocalDate date, String generatedBy) {
        synchronized (generationLock) {
            var existing = dailyProblemRepository.findCurrentDailySlotsByDate(date);
            var missing = slotRanges.stream().filter(range -> existing.stream()
                    .noneMatch(slot -> !slot.isRedrawn() && range.name().equalsIgnoreCase(slot.slot()))).toList();
            if (missing.isEmpty()) return;
            problemPoolService.ensureAvailable();
            for (SlotRange range : missing) {
                pickSlotProblem(date, range).ifPresent(problem ->
                        dailyProblemRepository.insertDailySlot(date, range.name(), problem, generatedBy));
            }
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

    private boolean sameProblem(CodeforcesApiService.SubmissionStatus submission, Integer contestId,
                                String problemIndex) {
        return contestId != null && contestId.equals(submission.contestId())
                && problemIndex != null && problemIndex.equalsIgnoreCase(submission.problemIndex());
    }

    /**
     * 将每日题记录转换为对外视图。
     *
     * @param type         题目类型。
     * @param dailyProblem 每日题实体。
     * @return 题目视图。
     */
    private ProblemView toProblemView(String type, DailyProblem dailyProblem) {
        return toProblemView(type, dailyProblem, false, 0);
    }

    private ProblemView toProblemView(String type, DailyProblem dailyProblem, boolean checkedIn, Integer score) {
        return new ProblemView(
                type,
                dailyProblem.date().toString(),
                dailyProblem.problemKey(),
                dailyProblem.contestId(),
                dailyProblem.problemIndex(),
                dailyProblem.name(),
                dailyProblem.rating(),
                dailyProblem.tags(),
                dailyProblem.sourceUrl(),
                checkedIn,
                score
        );
    }
}
