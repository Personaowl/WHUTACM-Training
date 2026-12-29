package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.WeeklyTrainingReport;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.AtCoderTrackingRepository;
import com.whut.training.repository.AuthTokenSessionRepository;
import com.whut.training.repository.UserRepository;
import com.whut.training.repository.WeeklyTrainingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class WeeklyTrainingServiceTest {
    @Autowired WeeklyTrainingService service;
    @SpyBean WeeklyTrainingRepository repository;
    @Autowired UserRepository users;
    @Autowired AtCoderTrackingRepository abc;
    @Autowired AuthTokenSessionRepository sessions;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TimeProvider time;
    @Autowired DailySubmissionVerifier verifier;
    @Autowired com.whut.training.repository.DailyCheckInJobRepository jobStore;
    @Autowired com.whut.training.repository.DailyProblemRepository dailyProblems;
    @Autowired com.whut.training.repository.TrainingDashboardRepository dashboard;
    @org.springframework.boot.test.mock.mockito.MockBean CodeforcesApiService cf;
    private final LocalDate week = LocalDate.of(2026, 10, 5);
    private User member;
    private User admin;

    private com.whut.training.domain.dto.CheckInResultResponse verifyAndRecordMakeup(
            User user, com.whut.training.domain.dto.DailyMakeupRequest request) {
        return verifier.verifyMakeup(user, request).get();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedTimeConfiguration {
        @Bean
        @Primary
        TimeProvider weeklyTestTime() {
            ZonedDateTime fixed = ZonedDateTime.of(2026, 10, 15, 12, 0, 0, 0, ZoneId.of("Asia/Shanghai"));
            return new TimeProvider() {
                @Override public LocalDate today() { return fixed.toLocalDate(); }
                @Override public LocalDateTime now() { return fixed.toLocalDateTime(); }
                @Override public long nowEpochSecond() { return fixed.toEpochSecond(); }
            };
        }
    }

    @BeforeEach
    void prepare() {
        member = createUser("member", UserRole.USER, MemberType.ACTIVE_TEAM);
        admin = createUser("admin", UserRole.ADMIN, MemberType.REGULAR);
    }

    @AfterEach
    void cleanup() {
        for (String table : List.of("weekly_training_audit", "weekly_training_record", "user_daily_slot_status",
                "user_daily_status", "auth_token_session", "atcoder_participation", "atcoder_requirement_member")) {
            jdbc.update("DELETE FROM " + table + " WHERE user_id IN (SELECT id FROM users WHERE username LIKE 'weekly-test-%')");
        }
        jdbc.update("DELETE FROM atcoder_contest WHERE contest_id LIKE 'weekly-test-%'");
        jdbc.update("DELETE FROM users WHERE username LIKE 'weekly-test-%'");
    }

    private User createUser(String suffix, UserRole role, MemberType type) {
        User user = new User(null, "weekly-test-" + suffix + "-" + UUID.randomUUID(), null, "hash", role);
        user.setMemberType(type);
        user.setAtcoderHandle("handle-" + UUID.randomUUID());
        return users.save(user);
    }

    private long epoch(LocalDate date) { return date.atStartOfDay(ZoneId.of("Asia/Shanghai")).toEpochSecond(); }

    private WeeklyTrainingReport.Member personal() { return service.personal(member, week).members().get(0); }

    @Test
    void briefingIsAggregateOnlyAndRequiresSuperAdmin() throws Exception {
        String path = "/api/admin/system/weekly-briefing";
        String auth = token(createUser("briefing", UserRole.SUPER_ADMIN, MemberType.REGULAR));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", token(member))).andExpect(status().isForbidden());
        mvc.perform(post(path).param("week", week.toString()).header("Authorization", token(admin)))
                .andExpect(status().isForbidden());
        daily(week, "easy", 9141);
        daily(week, "mid", 9142);
        daily(week.plusDays(1), "hard", 9143);
        jdbc.update("UPDATE user_daily_slot_status SET is_makeup=1 WHERE user_id=? AND submission_id IN (9142,9143)",
                member.getId());
        repository.ensureRecord(week, member.getId(), time.now().toString());
        jdbc.update("UPDATE weekly_training_record SET manual_status='EXEMPT' WHERE user_id=?", member.getId());
        mvc.perform(get(path).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queueEnabled").value(false))
                .andExpect(jsonPath("$.data.report.weekStart").value(week.toString()))
                .andExpect(jsonPath("$.data.report.days.length()").value(7))
                .andExpect(jsonPath("$.data.report.days[0].completed").value(1))
                .andExpect(jsonPath("$.data.report.days[0].viaMakeup").value(0))
                .andExpect(jsonPath("$.data.report.days[1].viaMakeup").value(1))
                .andExpect(jsonPath("$.data.report.exempt").value(1))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("weekly-test-"))));
        mvc.perform(get(path).param("week", time.today().toString()).header("Authorization", auth))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(post(path).param("week", week.toString()).header("Authorization", auth))
                .andExpect(status().isServiceUnavailable());
    }

    private String token(User user) {
        String token = "weekly-token-" + UUID.randomUUID();
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(user.getId(), token, token + "-refresh",
                time.nowEpochSecond() + 3600, time.nowEpochSecond() + 7200, time.nowEpochSecond()));
        return "Bearer " + token;
    }

    private void daily(LocalDate date, String slot, long submissionId) {
        jdbc.update("""
                INSERT INTO user_daily_slot_status (user_id, date, slot, problem_key, submission_id, verdict, checked_at, score)
                VALUES (?, ?, ?, ?, ?, 'OK', ?, ?)
                """, member.getId(), date.toString(), slot, "test-" + slot, submissionId, time.now().toString(),
                "hard".equals(slot) ? 1900 : 1200);
    }

    private String contest(String suffix, String status) {
        String id = "weekly-test-" + suffix;
        abc.upsertContest(id, id, epoch(week.plusDays(5)) + 21 * 3600,
                epoch(week.plusDays(5)) + 23 * 3600, "https://atcoder.jp/contests/abc001");
        abc.freezeActiveMembers(id);
        abc.upsertParticipation(id, member.getId(), "COMPLETED".equals(status), 1, 1000, true,
                800, 900, "COMPLETED".equals(status) ? 2 : 0, "", status, null);
        return id;
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void makeupRestoresAttendanceNotPointsAndExportsTheSameWeek() throws Exception {
        abc.updateSetting(1, 24, true, 0L, admin.getId());
        member.setCodeforcesHandle("makeup");
        users.save(member);
        for (int day = 1; day < 7; day++) daily(week.plusDays(day), "easy", day);
        contest("makeup", "COMPLETED");
        var problem = new com.whut.training.domain.entity.CfProblem("123-A", 123, "A", "Test", 1200,
                "math", false, null, 1, "https://codeforces.com/problemset/problem/123/A");
        dailyProblems.insertDailySlot(week, "easy", problem, "test");
        var request = new com.whut.training.domain.dto.DailyMakeupRequest(week, "123-A", 101L);
        when(cf.getMakeupSubmission("makeup", 101L)).thenReturn(java.util.Optional.of(
                new CodeforcesApiService.SubmissionStatus(101L, 123, "A", "OK", java.time.Instant.ofEpochSecond(epoch(week.plusDays(8))))));
        assertThat(personal().automaticStatus()).isEqualTo("INCOMPLETE");
        var points = users.findById(member.getId()).orElseThrow().getTotalPoints();
        assertThat(verifyAndRecordMakeup(member, request).score()).isZero();
        assertThat(users.findById(member.getId()).orElseThrow().getTotalPoints()).isEqualTo(points);
        assertThat(dailyProblems.findUserDailyStatus(member.getId(), week)).isEmpty();
        assertThat(dailyProblems.findDailyHistoryForUser(member.getId(), week, week).get(0).makeup()).isTrue();
        assertThat(dashboard.findActiveTeamDailyExport(week)).filteredOn(r -> r.userId().equals(member.getId()))
                .singleElement().satisfies(r -> assertThat(r.makeup()).isTrue());
        assertThat(personal().dailyCompletedDays()).isEqualTo(7);
        assertThat(personal().days().get(0).status()).isEqualTo("MAKEUP");
        assertThat(personal().automaticStatus()).isEqualTo("COMPLETED");
        assertThatThrownBy(() -> verifyAndRecordMakeup(member, request)).isInstanceOf(BusinessException.class);
        addMakeup(week, "mid", "B", 102L);
        addMakeup(week, "hard", "C", 103L);
        assertThat(personal().dailyCompletedDays()).isEqualTo(7);
        assertThat(personal().days().get(0).makeupCount()).isEqualTo(3);
        assertThat(personal().days().get(0).score()).isZero();
        String path = "/api/admin/training-dashboard/weekly-export";
        mvc.perform(get(path).param("week", week.toString()).header("Authorization", token(member)))
                .andExpect(status().isForbidden());
        byte[] data = mvc.perform(get(path).param("week", week.toString()).header("Authorization", token(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(data))) {
            var summary = workbook.getSheet("周训练汇总").getRow(4);
            assertThat(summary.getCell(5).getNumericCellValue()).isEqualTo(6);
            assertThat(summary.getCell(6).getNumericCellValue()).isEqualTo(1);
            assertThat(summary.getCell(9).getNumericCellValue()).isEqualTo(7200);
            assertThat(summary.getCell(13).getStringCellValue()).isEqualTo("已达标");
            assertThat(summary.getCell(15).getNumericCellValue()).isEqualTo(3);
            assertThat(workbook.getSheet("逐日考勤").getRow(4).getCell(8).getNumericCellValue()).isEqualTo(3);
            assertThat(workbook.getSheet("逐日考勤").getRow(4).getCell(3).getStringCellValue()).isEqualTo("已补交");
            assertThat(workbook.getSheet("ABC 场次").getRow(4).getCell(6).getNumericCellValue()).isEqualTo(2);
        }
    }

    @Test
    void weekExportHonorsCurrentMembershipAndPrivacyAcrossSheets() throws Exception {
        abc.updateSetting(1, 24, true, 0L, admin.getId());
        member.setRealName("测试真名");
        member.setDisplayName("测试真名同学");
        member.setCollege("测试学院");
        users.save(member);
        contest("privacy", "COMPLETED");
        repository.ensureRecord(week, admin.getId(), time.now().toString());
        var path = "/api/admin/training-dashboard/weekly-export";
        var auth = token(admin);
        for (boolean filtered : List.of(false, true)) {
            String flag = Boolean.toString(filtered);
            var bytes = mvc.perform(get(path).param("week", week.toString()).param("activeOnly", flag)
                    .param("hideRealNames", flag).header("Authorization", auth))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(3);
                var strings = workbook.getSharedStringSource().getSharedStringItems().toString();
                assertThat(strings).contains(member.getUsername());
                if (filtered) {
                    assertThat(strings).doesNotContain(admin.getUsername(), "测试真名", "测试学院");
                } else {
                    assertThat(strings).contains(admin.getUsername(), "测试真名", "测试学院");
                }
            }
        }
    }

    private void addMakeup(LocalDate date, String slot, String index, long id) {
        String key = "123-" + index;
        dailyProblems.insertDailySlot(date, slot, new com.whut.training.domain.entity.CfProblem(key, 123, index,
                "Test", slot.equals("mid") ? 1700 : 2100, "math", false, null, 1,
                "https://codeforces.com/problemset/problem/123/" + index), "test");
        when(cf.getMakeupSubmission("makeup", id)).thenReturn(java.util.Optional.of(
                new CodeforcesApiService.SubmissionStatus(id, 123, index, "OK", java.time.Instant.ofEpochSecond(epoch(date.plusDays(1))))));
        assertThat(verifyAndRecordMakeup(member, new com.whut.training.domain.dto.DailyMakeupRequest(date, key, id)).score()).isZero();
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void extraMakeupsDoNotChangeOnTimeDayOrPoints() {
        member.setCodeforcesHandle("makeup");
        users.save(member);
        var id = member.getId();
        dailyProblems.insertDailySlot(week, "easy", new com.whut.training.domain.entity.CfProblem("123-A", 123, "A",
                "Test", 1200, "math", false, null, 1, "https://codeforces.com/problemset/problem/123/A"), "test");
        dailyProblems.saveUserDailySlotStatus(id, week, "easy", "123-A", 100L, "OK", 1200);
        dailyProblems.saveUserDailyStatus(id, week, 100L, "OK", 1200);
        users.incrementTotalPoints(id, 1200);
        addMakeup(week, "mid", "B", 101L);
        addMakeup(week, "hard", "C", 102L);
        var result = personal();
        var day = result.days().get(0);
        assertThat(result.dailyCompletedDays()).isOne();
        assertThat(day.status()).isEqualTo("COMPLETED");
        assertThat(day.makeupCount()).isEqualTo(2);
        assertThat(day.easyCompleted() && day.midCompleted() && day.hardCompleted()).isTrue();
        assertThat(day.score()).isEqualTo(1200);
        assertThat(users.findById(id).orElseThrow().getTotalPoints()).isEqualTo(1200);
        assertThat(dailyProblems.findDailyHistoryForUser(id, week, week)).extracting(r -> r.makeup())
                .containsExactly(false, true, true);
        assertThatThrownBy(() -> verifyAndRecordMakeup(member,
                new com.whut.training.domain.dto.DailyMakeupRequest(week, "123-A", 104L)))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo(409));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void regularMemberCanMakeUpThroughJobWithoutJoiningTheTeamDashboard() {
        User regular = createUser("regular", UserRole.USER, MemberType.REGULAR);
        regular.setCodeforcesHandle("regular-makeup");
        users.save(regular);
        var problem = new com.whut.training.domain.entity.CfProblem("123-A", 123, "A", "Test", 1200,
                "math", false, null, 1, "https://codeforces.com/problemset/problem/123/A");
        dailyProblems.insertDailySlot(week, "easy", problem, "test");
        var request = new com.whut.training.domain.dto.DailyMakeupRequest(week, problem.problemKey(), 101L);
        when(cf.getMakeupSubmission("regular-makeup", 101L)).thenReturn(java.util.Optional.of(
                new CodeforcesApiService.SubmissionStatus(101L, 123, "A", "OK", java.time.Instant.ofEpochSecond(epoch(week)))));
        var jobs = new DailyCheckInJobService(verifier, time, Runnable::run, jobStore);
        var job = jobs.submitMakeup(regular, request);
        var progress = service.personal(regular, week).members().get(0);
        assertThat(progress.canExplain()).isFalse();
        assertThat(progress.dailyCompletedDays()).isEqualTo(1);
        assertThat(progress.days().get(0).status()).isEqualTo("MAKEUP");
        assertThat(progress.days().get(0).score()).isZero();
        assertThat(job.status()).isEqualTo("SUCCEEDED");
        assertThat(job.result().score()).isZero();
        assertThat(dailyProblems.findDailyHistoryForUser(regular.getId(), week, week))
                .singleElement().satisfies(item -> assertThat(item.makeup()).isTrue());
        assertThat(service.dashboard(admin, week).members()).extracting(WeeklyTrainingReport.Member::userId)
                .doesNotContain(regular.getId());
        assertThat(dashboard.findActiveTeamDailyExport(week)).noneMatch(row -> row.userId().equals(regular.getId()));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void makeupRejectsAChangedBindingBeforeRecording() {
        User regular = createUser("rebound", UserRole.USER, MemberType.REGULAR);
        regular.setCodeforcesHandle("new-handle");
        users.save(regular);
        var recorder = new DailyCheckInRecorder(dailyProblems, users);
        var request = new com.whut.training.domain.dto.DailyMakeupRequest(week, "123-A", 101L);
        assertThatThrownBy(() -> recorder.recordMakeup(regular.getId(), "old-handle", request))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(403));
        assertThat(dailyProblems.findUserDailySlotStatus(regular.getId(), week, "123-A")).isEmpty();
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void rejectsUnboundOutOfWindowUnpublishedWrongAndOldSubmissions() {
        member.setCodeforcesHandle("makeup");
        var request = new com.whut.training.domain.dto.DailyMakeupRequest(week, "123-A", 101L);
        assertThatThrownBy(() -> verifyAndRecordMakeup(admin, request)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(400));
        for (var date : List.of(time.today(), time.today().plusDays(1), time.today().minusDays(30), week)) {
            assertThatThrownBy(() -> verifyAndRecordMakeup(member,
                    new com.whut.training.domain.dto.DailyMakeupRequest(date, "123-A", 101L))).isInstanceOf(BusinessException.class);
        }
        verifyNoInteractions(cf);
        dailyProblems.insertDailySlot(week, "easy", new com.whut.training.domain.entity.CfProblem("123-A", 123, "A",
                "Test", 1200, "math", false, null, 1, "https://codeforces.com/problemset/problem/123/A"), "test");
        var start = java.time.Instant.ofEpochSecond(epoch(week));
        for (var bad : List.of(new CodeforcesApiService.SubmissionStatus(101L, 123, "A", "OK", start.minusSeconds(1)),
                new CodeforcesApiService.SubmissionStatus(101L, 123, "B", "OK", start),
                new CodeforcesApiService.SubmissionStatus(101L, 123, "A", "WRONG_ANSWER", start))) {
            when(cf.getMakeupSubmission("makeup", 101L)).thenReturn(java.util.Optional.of(bad));
            assertThatThrownBy(() -> verifyAndRecordMakeup(member, request)).isInstanceOf(BusinessException.class);
        }
        assertThat(dailyProblems.findUserDailySlotStatus(member.getId(), week, "123-A")).isEmpty();
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void mondaySundayBoundariesAndDailyDeduplicationAreCorrect() {
        abc.updateSetting(1, 24, true, 0L, admin.getId());
        daily(week.minusDays(1), "easy", 1);
        daily(week, "easy", 2);
        daily(week, "hard", 3);
        daily(week, "mid", 6);
        daily(week.plusDays(6), "easy", 4);
        daily(week.plusDays(7), "easy", 5);
        abc.upsertContest("weekly-test-last-second", "Sunday contest", epoch(week.plusDays(7)) - 1,
                epoch(week.plusDays(7)) + 6000, "https://atcoder.jp/contests/abc001");
        abc.upsertContest("weekly-test-next-week", "Monday contest", epoch(week.plusDays(7)),
                epoch(week.plusDays(7)) + 6000, "https://atcoder.jp/contests/abc002");
        jdbc.update("""
                INSERT INTO user_daily_status (user_id, date, submission_id, verdict, checked_at, score)
                VALUES (?, ?, 6, 'OK', ?, 1900)
                """, member.getId(), week.toString(), time.now().toString());
        var report = service.personal(member, week.plusDays(6));
        assertThat(report.weekStart()).isEqualTo("2026-10-05");
        assertThat(report.weekEnd()).isEqualTo("2026-10-11");
        assertThat(report.members().get(0).dailyCompletedDays()).isEqualTo(2);
        assertThat(report.members().get(0).days()).hasSize(7);
        assertThat(report.members().get(0).contests()).extracting(WeeklyTrainingReport.Contest::contestId)
                .containsExactly("weekly-test-last-second");
        var monday = report.members().get(0).days().get(0);
        assertThat(monday.easyCompleted()).isTrue();
        assertThat(monday.midCompleted()).isTrue();
        assertThat(monday.hardCompleted()).isTrue();
        assertThat(monday.score()).isEqualTo(1900);
        assertThat(WeeklyTrainingService.weekStart(LocalDate.of(2027, 1, 3))).isEqualTo(LocalDate.of(2026, 12, 28));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void abcIsInformationalEvenWhenEnabled() {
        abc.updateSetting(1, 24, true, 0L, admin.getId());
        assertThat(personal().effectiveStatus()).isEqualTo("INCOMPLETE");
        for (int i = 0; i < 7; i++) daily(week.plusDays(i), "easy", 100 + i);
        assertThat(personal().effectiveStatus()).isEqualTo("COMPLETED");
        contest("error", "DATA_ERROR");
        assertThat(personal().contestStatus()).isEqualTo("DATA_ERROR");
        assertThat(personal().effectiveStatus()).isEqualTo("COMPLETED");
        contest("done", "COMPLETED");
        assertThat(personal().effectiveStatus()).isEqualTo("COMPLETED");
        assertThat(personal().contests()).hasSize(2);
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void disabledByDefaultAndPausedReportsSkipAbcWithoutDeletingIt() throws Exception {
        assertThat(abc.getSetting().enabled()).isFalse();
        contest("paused", "ABSENT");
        for (int i = 0; i < 7; i++) daily(week.plusDays(i), "easy", 100 + i);
        assertThat(personal().effectiveStatus()).isEqualTo("COMPLETED");
        assertThat(personal().contests()).isEmpty();
        assertThat(personal().contestStatus()).isNull();
        verify(repository, never()).findContests(anyLong(), anyLong(), anyLong());
        verify(repository, never()).findParticipation(anyLong(), anyLong(), any());
        mvc.perform(get("/api/admin/atcoder-abc").header("Authorization", token(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.setting.enabled").value(false));
        var bytes = mvc.perform(get("/api/admin/training-dashboard/weekly-export").param("week", week.toString())
                .header("Authorization", token(admin))).andReturn().getResponse().getContentAsByteArray();
        try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))) {
            assertThat(book.getSheet("ABC 场次")).isNull();
            assertThat(book.getSheet("周训练汇总").getRow(4).getCell(13).getStringCellValue()).isEqualTo("已达标");
        }
        String path = "/api/admin/atcoder-abc/setting";
        String enable = "{\"minimumAcCount\":1,\"graceHours\":24,\"enabled\":true}";
        mvc.perform(patch(path).header("Authorization", token(member)).contentType(MediaType.APPLICATION_JSON).content(enable))
                .andExpect(status().isForbidden());
        mvc.perform(patch(path).header("Authorization", token(admin)).contentType(MediaType.APPLICATION_JSON).content(enable))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.setting.enabled").value(true));
        mvc.perform(get(path).header("Authorization", token(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.enabled").value(true));
        assertThat(personal().contestStatus()).isEqualTo("ABSENT");
        assertThat(personal().effectiveStatus()).isEqualTo("COMPLETED");
        mvc.perform(patch(path).header("Authorization", token(admin))
                .contentType(MediaType.APPLICATION_JSON).content("{\"minimumAcCount\":1,\"graceHours\":24,\"enabled\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.setting.enabled").value(false));
        assertThat(abc.getSetting().enabled()).isFalse();
    }

    @Test
    void currentWeekIsInProgressAndFutureDaysNeverCountAsMissedOrCompleted() {
        LocalDate currentWeek = LocalDate.of(2026, 10, 12);
        daily(currentWeek.plusDays(5), "easy", 200);
        var report = service.personal(member, currentWeek).members().get(0);
        assertThat(report.automaticStatus()).isEqualTo("IN_PROGRESS");
        assertThat(report.dailyCompletedDays()).isZero();
        assertThat(report.days().get(5).status()).isEqualTo("UPCOMING");
        assertThatThrownBy(() -> service.personal(member, currentWeek.plusWeeks(1)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void explanationApprovalAndAutomaticRestorePreserveRawTrainingAndAuditHistory() {
        contest("absent", "ABSENT");
        daily(week, "easy", 300);
        var submitted = service.explain(member, week, new WeeklyTrainingReport.ExplanationRequest("  请假  ", 0L)).members().get(0);
        assertThat(submitted.explanation().content()).isEqualTo("请假");
        assertThat(submitted.explanation().reviewStatus()).isEqualTo("PENDING");
        var approved = service.review(admin, week, member.getId(), new WeeklyTrainingReport.ReviewRequest(
                "APPROVE", "EXEMPT", "核实请假，本周豁免", submitted.version())).members().get(0);
        assertThat(approved.effectiveStatus()).isEqualTo("EXEMPT");
        assertThat(approved.automaticStatus()).isEqualTo("INCOMPLETE");
        assertThat(approved.explanation().reviewer()).isEqualTo(admin.getUsername());
        assertThat(approved.history()).hasSize(2);
        assertThat(approved.dailyCompletedDays()).isEqualTo(1);
        assertThat(users.findById(member.getId()).orElseThrow().getTotalPoints()).isZero();
        var restored = service.review(admin, week, member.getId(), new WeeklyTrainingReport.ReviewRequest(
                "ADJUST", "AUTO", "撤销误操作，恢复自动判定", approved.version())).members().get(0);
        assertThat(restored.effectiveStatus()).isEqualTo("INCOMPLETE");
        assertThat(restored.manualStatus()).isEqualTo("AUTO");
        assertThat(restored.history()).hasSize(3);
        assertThat(service.personal(member, week.plusWeeks(1)).members().get(0).manualStatus()).isEqualTo("AUTO");
        assertThat(service.personal(member, week.plusWeeks(1)).members().get(0).history()).isEmpty();
    }

    @Test
    void updatingAnExplanationInvalidatesStaleReviewsWithoutRemovingAnExistingOverride() {
        var original = service.explain(member, week, new WeeklyTrainingReport.ExplanationRequest("请假", 0L)).members().get(0);
        var approved = service.review(admin, week, member.getId(), new WeeklyTrainingReport.ReviewRequest(
                "APPROVE", "EXEMPT", "同意", original.version())).members().get(0);
        var updated = service.explain(member, week, new WeeklyTrainingReport.ExplanationRequest("补充情况", approved.version())).members().get(0);
        assertThat(updated.explanation().reviewStatus()).isEqualTo("PENDING");
        assertThat(updated.effectiveStatus()).isEqualTo("EXEMPT");
        assertThatThrownBy(() -> service.review(admin, week, member.getId(), new WeeklyTrainingReport.ReviewRequest(
                "REJECT", null, "旧页面审核", approved.version())))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo(409));
        assertThat(personal().explanation().content()).isEqualTo("补充情况");
        assertThat(personal().history()).hasSize(3);
        var rejected = service.review(admin, week, member.getId(), new WeeklyTrainingReport.ReviewRequest(
                "REJECT", null, "需补充证明", updated.version())).members().get(0);
        assertThat(rejected.explanation().reviewStatus()).isEqualTo("REJECTED");
        assertThat(rejected.effectiveStatus()).isEqualTo("EXEMPT");
    }

    @Test
    void concurrentReviewersCannotBothOverwriteTheSameRevision() throws Exception {
        var record = service.explain(member, week, new WeeklyTrainingReport.ExplanationRequest("冲突说明", 0L)).members().get(0);
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> approve = () -> {
                try {
                    service.review(admin, week, member.getId(), new WeeklyTrainingReport.ReviewRequest(
                            "APPROVE", "EXEMPT", "已核实", record.version()));
                    return 200;
                } catch (BusinessException failure) { return failure.getCode(); }
            };
            var results = executor.invokeAll(List.of(approve, approve), 10, TimeUnit.SECONDS);
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 409);
        } finally { executor.shutdownNow(); }
        assertThat(personal().history()).hasSize(2);
    }

    @Test
    void failureToWriteAuditRollsBackTheExplanationToo() {
        doThrow(new DataIntegrityViolationException("simulated audit failure")).when(repository)
                .appendAudit(any(), anyLong(), anyLong(), anyString(), anyString(), nullable(String.class), anyString());
        assertThatThrownBy(() -> service.explain(member, week,
                new WeeklyTrainingReport.ExplanationRequest("不能丢失审计", 0L)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(personal().explanation().reviewStatus()).isEqualTo("NONE");
        assertThat(personal().version()).isZero();
        assertThat(personal().history()).isEmpty();
    }

    @Test
    void personalWeekDoesNotRequireOrCreateATeamRecord() throws Exception {
        User regular = createUser("personal", UserRole.USER, MemberType.REGULAR);
        String bearer = token(regular);
        mvc.perform(get("/api/weekly-training/me").param("userId", member.getId().toString())
                        .header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.members.length()").value(1))
                .andExpect(jsonPath("$.data.members[0].userId").value(regular.getId()))
                .andExpect(jsonPath("$.data.members[0].days.length()").value(7))
                .andExpect(jsonPath("$.data.members[0].dailyCompletedDays").value(0))
                .andExpect(jsonPath("$.data.members[0].days[3].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.members[0].days[4].status").value("UPCOMING"))
                .andExpect(jsonPath("$.data.members[0].canExplain").value(false));
        var monday = WeeklyTrainingService.weekStart(time.today());
        assertThat(repository.findRecords(monday, regular.getId())).isEmpty();
        assertThat(service.dashboard(admin, monday).members()).noneMatch(m -> m.userId().equals(regular.getId()));
        assertThatThrownBy(() -> service.explain(regular, monday,
                new WeeklyTrainingReport.ExplanationRequest("无考核", 0L)))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo(404));
    }

    @Test
    void capturedRosterKeepsHistoricalRecordsAfterMemberRetires() {
        service.captureCurrentRoster();
        member.setMemberType(MemberType.REGULAR);
        users.save(member);
        assertThat(service.personal(member, LocalDate.of(2026, 10, 12)).members().get(0).canExplain()).isTrue();
        daily(week, "mid", 81L);
        daily(week, "easy", 82L);
        var personal = personal();
        assertThat(personal.dailyCompletedDays()).isEqualTo(1);
        assertThat(personal.days().get(0).easyCompleted()).isTrue();
        assertThat(personal.days().get(0).midCompleted()).isTrue();
        assertThat(personal.canExplain()).isFalse();
        assertThat(personal.contests()).isEmpty();
        assertThat(service.dashboard(admin, week).members()).noneMatch(m -> m.userId().equals(member.getId()));
        assertThatThrownBy(() -> service.explain(member, week,
                new WeeklyTrainingReport.ExplanationRequest("不存在的周", 0L)))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo(404));
    }

    @Test
    void httpSubmissionAndReviewRoundTripKeepsChineseTextAndReturnsTheUpdatedVersion() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        mvc.perform(post("/api/weekly-training/me/explanation").param("week", week.toString())
                        .header("Authorization", token(member)).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(new WeeklyTrainingReport.ExplanationRequest("考试冲突，请假一天", 0L))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.members[0].version").value(1))
                .andExpect(result -> assertThat(mapper.readTree(result.getResponse().getContentAsByteArray())
                        .at("/data/members/0/explanation/content").asText()).isEqualTo("考试冲突，请假一天"));
        mvc.perform(post("/api/admin/weekly-training/" + member.getId() + "/review").param("week", week.toString())
                        .header("Authorization", token(admin)).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(new WeeklyTrainingReport.ReviewRequest("APPROVE", "EXEMPT", "核实无误", 1L))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.members[0].effectiveStatus").value("EXEMPT"))
                .andExpect(jsonPath("$.data.members[0].version").value(2));
        mvc.perform(get("/api/weekly-training/me").param("week", week.toString()).header("Authorization", token(member)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.members[0].explanation.reviewStatus").value("APPROVED"));
    }

    @Test
    void httpPrivacyAdminAuthorizationAndInputValidationAreEnforced() throws Exception {
        User other = createUser("other", UserRole.USER, MemberType.ACTIVE_TEAM);
        service.explain(other, week, new WeeklyTrainingReport.ExplanationRequest("私密情况", 0L));
        String bearer = token(member);
        mvc.perform(get("/api/weekly-training/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/weekly-training/me").param("week", week.toString()).param("userId", other.getId().toString())
                        .header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.members.length()").value(1))
                .andExpect(jsonPath("$.data.members[0].userId").value(member.getId()))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                        .doesNotContain("私密情况"));
        mvc.perform(get("/api/admin/weekly-training").header("Authorization", bearer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/weekly-training/" + other.getId() + "/review").param("week", week.toString())
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"APPROVE\",\"status\":\"EXEMPT\",\"note\":\"假审核\",\"version\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/weekly-training").param("week", week.toString()).header("Authorization", token(admin)))
                .andExpect(status().isOk()).andExpect(result -> assertThat(result.getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains("私密情况"));
        mvc.perform(get("/api/weekly-training/me").param("week", "bad-date").header("Authorization", bearer))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/weekly-training/me/explanation").param("week", week.toString())
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\" \",\"version\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/weekly-training/me/explanation").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"原因\",\"version\":0}"))
                .andExpect(status().isBadRequest());
    }
}
