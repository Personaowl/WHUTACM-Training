package com.whut.training.service;

import com.whut.training.exception.BusinessException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.Executor;

@Service
public class TaskCenter {
    private static final String DAILY = "${app.daily-problem.cron:0 5 0 * * *}";
    private static final String POOL = "${app.daily-problem.sync-cron:0 0 */6 * * *}";
    private static final String ZONE = "${app.daily-problem.zone:Asia/Shanghai}";
    private static final String ROSTER = "${app.weekly-training.roster-delay-ms:1800000}";
    private static final String ABC = "${app.atcoder-tracking.fixed-delay-ms:1800000}";
    private final DailyProblemGenerator daily;
    private final ProblemPoolService pool;
    private final ContestArchiveJob archive;
    private final WeeklyTrainingService weekly;
    private final AtCoderTrackingService abc;
    private final TaskRunLog runs;
    private final Executor executor;
    private final Environment env;

    public record Task(String key, String title, String schedule, boolean enabled, boolean running,
                       List<TaskRunLog.Run> history) {}

    public TaskCenter(DailyProblemGenerator daily, ProblemPoolService pool, ContestArchiveJob archive,
                      WeeklyTrainingService weekly, AtCoderTrackingService abc, TaskRunLog runs,
                      @Qualifier("opsExecutor") Executor executor, Environment env) {
        this.daily = daily;
        this.pool = pool;
        this.archive = archive;
        this.weekly = weekly;
        this.abc = abc;
        this.runs = runs;
        this.executor = executor;
        this.env = env;
    }

    @Scheduled(cron = DAILY, zone = ZONE)
    public void generate() { run("daily", false); }

    @Scheduled(cron = POOL, zone = ZONE)
    public void catalog() { pool.sync(false); }

    @Scheduled(fixedDelayString = ROSTER, initialDelayString = "${app.weekly-training.roster-initial-delay-ms:45000}")
    public void roster() { run("roster", false); }

    @Scheduled(fixedDelayString = ABC, initialDelayString = "${app.atcoder-tracking.initial-delay-ms:30000}")
    public void track() { run("abc", false); }

    private String schedule(String expression) {
        String value = env.resolveRequiredPlaceholders(expression);
        if (expression.equals(ROSTER) || expression.equals(ABC)) {
            long ms = Long.parseLong(value);
            return "间隔 " + (ms % 60000 == 0 ? ms / 60000 + " 分钟" : ms + " 毫秒");
        }
        return switch (value) {
            case "0 5 0 * * *" -> "每天 00:05";
            case "0 0 0 * * MON" -> "每周一 00:00";
            case "-" -> "自动调度已关闭";
            default -> value;
        } + " · " + env.resolveRequiredPlaceholders(ZONE);
    }

    private Task task(String key, String title, String schedule, boolean enabled) {
        return new Task(key, title, schedule, enabled, runs.running(key), runs.history(key));
    }

    public List<Task> list() {
        return List.of(task("daily", "每日一题补齐", schedule(DAILY), true),
                task("pool", "Codeforces 题库同步", schedule(POOL), true),
                task("archive", "已结束比赛归档", env.getProperty("contests.warmup-enabled", Boolean.class, true)
                        ? "每天 05:00 北京时间 · 每 15 分钟补查" : "自动调度已关闭", true),
                task("roster", "周训练名册同步", schedule(ROSTER), true),
                task("abc", "AtCoder ABC 统计", schedule(ABC), abc.getSetting().enabled()));
    }

    public void trigger(String key) { run(key, true); }

    private void run(String key, boolean manual) {
        switch (key) {
            case "archive" -> archive.syncNow();
            case "pool" -> pool.sync(manual);
            case "roster" -> submit(key, manual, () -> {
                weekly.captureCurrentRoster();
                return TaskRunLog.Result.ok("名册已同步");
            });
            case "daily" -> submit(key, manual, () -> {
                int missing = daily.generateDailyProblemByScheduler();
                return missing == 0 ? TaskRunLog.Result.ok("今日三个档位已齐全")
                        : new TaskRunLog.Result("PARTIAL", "仍有 " + missing + " 个档位缺题，请检查题库");
            });
            case "abc" -> {
                if (!abc.getSetting().enabled()) {
                    if (manual) throw new BusinessException(409, "ABC 统计已关闭");
                    return;
                }
                submit(key, manual, () -> abc.synchronize(false) ? TaskRunLog.Result.ok("已检查到期场次")
                        : new TaskRunLog.Result("PARTIAL", "统计已关闭或部分选手数据暂不可用"));
            }
            default -> throw new BusinessException(404, "任务不存在");
        }
    }

    private void submit(String key, boolean manual, java.util.function.Supplier<TaskRunLog.Result> action) {
        runs.submit(key, manual, manual ? executor : Runnable::run, action);
    }
}
