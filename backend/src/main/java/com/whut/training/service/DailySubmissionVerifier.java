package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.CheckInResultResponse;
import com.whut.training.domain.dto.DailyMakeupRequest;
import com.whut.training.domain.entity.User;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.DailyProblemRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.function.Supplier;

/** Verify with CF outside the transaction; the returned action only writes local results. */
@Service
public class DailySubmissionVerifier {
    private final DailyProblemGenerator generator;
    private final DailyProblemRepository dailyProblemRepository;
    private final CodeforcesApiService codeforcesApiService;
    private final TimeProvider timeProvider;
    private final DailyCheckInRecorder checkInRecorder;

    public DailySubmissionVerifier(DailyProblemGenerator generator, DailyProblemRepository dailyProblemRepository,
            CodeforcesApiService codeforcesApiService, TimeProvider timeProvider, DailyCheckInRecorder checkInRecorder) {
        this.generator = generator;
        this.dailyProblemRepository = dailyProblemRepository;
        this.codeforcesApiService = codeforcesApiService;
        this.timeProvider = timeProvider;
        this.checkInRecorder = checkInRecorder;
    }

    public Supplier<CheckInResultResponse> verifyCheckIn(User user, Long submissionId, LocalDate targetDate) {
        String codeforcesHandle = requireCodeforcesHandle(user);
        LocalDate today = timeProvider.today();
        LocalDate date = targetDate == null ? today : targetDate;
        var slots = date.equals(today) ? generator.todayProblems(date) : generator.publishedProblems(date);
        if (slots.isEmpty()) throw new BusinessException(400, "该日没有已发布的每日题");

        CodeforcesApiService.SubmissionStatus submissionStatus = codeforcesApiService
                .getSubmissionStatus(codeforcesHandle, submissionId)
                .orElseThrow(() -> new BusinessException(
                        400,
                        "未在该用户最近30条提交中找到此ID，请确认账号与提交编号（submissionId=" + submissionId + "）"
                ));
        var matched = slots.stream()
                .filter(slot -> sameProblem(submissionStatus, slot.contestId(), slot.problemIndex()))
                .findFirst().orElseThrow(() -> new BusinessException(400, "提交不匹配今日题目，实际题目为 "
                        + submissionStatus.contestId() + submissionStatus.problemIndex()));
        if (!"OK".equalsIgnoreCase(submissionStatus.verdict())) {
            throw new BusinessException(400, "submission is not accepted, verdict=" + submissionStatus.verdict());
        }
        Long userId = user.getId();
        return () -> checkInRecorder.record(userId, date, matched.slot(), matched.problemKey(), submissionId,
                submissionStatus.verdict(), matched.rating() == null ? 0 : matched.rating());
    }

    public Supplier<CheckInResultResponse> verifyMakeup(User user, DailyMakeupRequest request) {
        String handle = requireCodeforcesHandle(user);
        LocalDate date = request.date();
        LocalDate today = timeProvider.today();
        if (!date.isBefore(today) || date.isBefore(today.minusDays(29))) {
            throw new BusinessException(400, "只能补交近 30 天历史中的过往日期");
        }
        if (dailyProblemRepository.findUserDailySlotStatus(user.getId(), date, request.problemKey()).isPresent()) {
            throw new BusinessException(409, "该题已完成，无需重复补交");
        }
        var slot = generator.publishedProblems(date).stream()
                .filter(problem -> request.problemKey().equals(problem.problemKey()))
                .findFirst().orElseThrow(() -> new BusinessException(400, "该日无此有效题目"));
        var submission = codeforcesApiService.getMakeupSubmission(handle, request.submissionId())
                .orElseThrow(() -> new BusinessException(400, "本人最近 500 条 CF 提交中没有此 ID，请核对或重新提交"));
        if (!"OK".equalsIgnoreCase(submission.verdict()) || !sameProblem(submission,
                slot.contestId(),
                slot.problemIndex())) {
            throw new BusinessException(400, "请填写所选题目在本人 CF 账号上的 AC 提交 ID");
        }
        if (submission.creationTime() == null || submission.creationTime().isBefore(
                date.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant())
                || submission.creationTime().getEpochSecond() > timeProvider.nowEpochSecond()) {
            throw new BusinessException(400, "仅接受题目当日零点（北京时间）至今的提交");
        }
        Long userId = user.getId();
        return () -> checkInRecorder.recordMakeup(userId, handle, request);
    }

    private String requireCodeforcesHandle(User user) {
        if (user == null || user.getCodeforcesHandle() == null || user.getCodeforcesHandle().isBlank()) {
            throw new BusinessException(400, "请先在「账号绑定」中绑定本人的 Codeforces 账号");
        }
        return user.getCodeforcesHandle();
    }

    private boolean sameProblem(CodeforcesApiService.SubmissionStatus submission, Integer contestId,
                                String problemIndex) {
        return contestId != null && contestId.equals(submission.contestId())
                && problemIndex != null && problemIndex.equalsIgnoreCase(submission.problemIndex());
    }
}
