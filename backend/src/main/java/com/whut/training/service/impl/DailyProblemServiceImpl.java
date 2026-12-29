package com.whut.training.service.impl;

import com.whut.training.aspect.annotation.ServiceLog;
import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.DailyProblemHistoryItem;
import com.whut.training.domain.dto.DailyProblemTodayResponse;
import com.whut.training.domain.dto.ProblemView;
import com.whut.training.domain.entity.DailyProblemSlot;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.entity.UserDailyStatus;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.service.DailyProblemGenerator;
import com.whut.training.service.DailyProblemService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 每日题查询与管理入口。提交校验由异步任务单独调用。 */
@Service
@ServiceLog
public class DailyProblemServiceImpl implements DailyProblemService {
    private static final Logger log = LoggerFactory.getLogger(DailyProblemServiceImpl.class);
    private final DailyProblemRepository dailyProblemRepository;
    private final DailyProblemGenerator generator;
    private final TimeProvider timeProvider;

    public DailyProblemServiceImpl(DailyProblemRepository dailyProblemRepository,
            DailyProblemGenerator generator, TimeProvider timeProvider) {
        this.dailyProblemRepository = dailyProblemRepository;
        this.generator = generator;
        this.timeProvider = timeProvider;
    }

    @Override
    public DailyProblemTodayResponse getToday(User user) {
        LocalDate today = timeProvider.today();
        var slots = generator.todayProblems(today);
        var status = dailyProblemRepository.findUserDailyStatus(user.getId(), today);
        int score = status.map(UserDailyStatus::score).orElse(0);
        // The daily maximum is not evidence of completing any particular slot.
        boolean legacy = slots.size() == 1 && "daily".equals(slots.get(0).slot());
        Map<String, Integer> scores = legacy ? Map.of()
                : dailyProblemRepository.findSlotScores(user.getId(), today);
        var problems = slots.stream().map(slot -> legacy
                ? view(slot, status.isPresent(), score)
                : view(slot, scores.containsKey(slot.problemKey()), scores.getOrDefault(slot.problemKey(), 0)))
                .toList();
        return new DailyProblemTodayResponse(problems, status.isPresent(), score, today.toString(), true);
    }

    @Override
    public List<DailyProblemHistoryItem> getHistory(User user, int days) {
        LocalDate today = timeProvider.today();
        generator.ensureDailySlots(today, "history");
        int historyDays = days <= 0 ? 30 : Math.min(days, 30);
        LocalDate startDate = today.minusDays(historyDays - 1L);
        return dailyProblemRepository.findDailyHistoryForUser(user.getId(), startDate, today);
    }

    @Override
    public boolean ensureTodaySlots() {
        try {
            generator.ensureDailySlots(timeProvider.today(), "api-home");
            return true;
        } catch (BusinessException ex) {
            if (ex.getCode() != 503) {
                throw ex;
            }
            log.debug("Problem pool is still initializing; home overview will be returned without daily slots");
            return false;
        }
    }

    @Override
    public ProblemView regenerateTodayByAdmin(User adminUser) {
        requireAdmin(adminUser);
        return view(generator.regenerateLegacyToday(), false, 0);
    }

    @Override
    public ProblemView adminRedrawSlot(User adminUser, LocalDate date, String slot, boolean confirm) {
        requireAdmin(adminUser);
        return view(generator.redraw(date, slot), false, 0);
    }

    private void requireAdmin(User user) {
        if (user == null || (user.getRole() != UserRole.ADMIN && user.getRole() != UserRole.SUPER_ADMIN)) {
            throw new BusinessException(403, "admin role required");
        }
    }

    private ProblemView view(DailyProblemSlot slot, boolean checkedIn, int score) {
        return new ProblemView(slot.slot().toUpperCase(Locale.ROOT), slot.date().toString(), slot.problemKey(),
                slot.contestId(), slot.problemIndex(), slot.name(), slot.rating(), slot.tags(), slot.sourceUrl(),
                checkedIn, score);
    }
}
