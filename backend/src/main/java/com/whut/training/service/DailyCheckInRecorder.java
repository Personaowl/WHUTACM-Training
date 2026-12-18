package com.whut.training.service;

import com.whut.training.domain.dto.CheckInResultResponse;
import com.whut.training.domain.dto.DailyMakeupRequest;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.exception.BusinessException;
import com.whut.training.domain.entity.UserDailyStatus;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/** Commits slot completion, daily score and total points together, without holding a connection during CF calls. */
@Service
public class DailyCheckInRecorder {
    private final DailyProblemRepository dailyProblemRepository;
    private final UserRepository userRepository;

    public DailyCheckInRecorder(DailyProblemRepository dailyProblemRepository, UserRepository userRepository) {
        this.dailyProblemRepository = dailyProblemRepository;
        this.userRepository = userRepository;
    }

    /** A makeup counts for attendance only. Leave the score and ranking timestamp ledger untouched. */
    @Transactional
    public CheckInResultResponse recordMakeup(Long userId, String handle, DailyMakeupRequest request) {
        userRepository.lockForCheckIn(userId);
        userRepository.findById(userId)
                .filter(u -> u.getMemberType() == MemberType.ACTIVE_TEAM && handle.equalsIgnoreCase(u.getCodeforcesHandle()))
                .orElseThrow(() -> new BusinessException(403, "队员身份或 CF 绑定已变更，请刷新页面"));
        LocalDate date = request.date();
        // Recheck this problem under the user lock: another slot on this date is independent.
        var problem = dailyProblemRepository.findDailyHistoryForUser(userId, date, date).stream()
                .filter(p -> request.problemKey().equals(p.problemKey())).findFirst()
                .orElseThrow(() -> new BusinessException(409, "题目状态已更新，请刷新历史记录"));
        if (problem.checkedIn()) throw new BusinessException(409, "该题已完成，无需重复补交");
        if (dailyProblemRepository.usedSubmission(userId, request.submissionId())) {
            throw new BusinessException(409, "该提交已用于每日一题，请更换提交 ID");
        }
        dailyProblemRepository.insertMakeup(userId, date, problem.slot(), problem.problemKey(), request.submissionId());
        return new CheckInResultResponse(problem.slot().toUpperCase(java.util.Locale.ROOT), true,
                request.submissionId(), "OK", 0);
    }

    @Transactional
    public CheckInResultResponse record(Long userId, LocalDate date, String slot, String problemKey,
                                        Long submissionId, String verdict, int score) {
        userRepository.lockForCheckIn(userId);
        int slotScore = dailyProblemRepository.findUserDailySlotStatus(userId, date, problemKey)
                .map(UserDailyStatus::score)
                .map(previous -> Math.max(previous, score))
                .orElse(score);
        dailyProblemRepository.saveUserDailySlotStatus(
                userId, date, slot, problemKey, submissionId, verdict, slotScore
        );
        int oldScore = dailyProblemRepository.findUserDailyStatus(userId, date)
                .map(UserDailyStatus::score).orElse(0);
        int nextScore = Math.max(oldScore, dailyProblemRepository.maxUserDailySlotScore(userId, date));
        dailyProblemRepository.upsertUserDailyStatus(userId, date, submissionId, verdict, nextScore);
        if (nextScore > oldScore) {
            userRepository.incrementTotalPoints(userId, nextScore - oldScore);
        } else {
            // The tie-break timestamp may change even when the daily maximum score does not.
            userRepository.invalidateRanking();
        }
        return new CheckInResultResponse(slot.toUpperCase(java.util.Locale.ROOT), true, submissionId, verdict, nextScore);
    }
}
