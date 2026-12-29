package com.whut.training.service;

import com.whut.training.exception.BusinessException;
import com.whut.training.repository.ProblemCatalogRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.concurrent.Executor;

/** Scheduled, manual and cold-start loads share the task centre's pool gate. */
@Service
public class ProblemPoolService {
    private final ProblemCatalogRepository catalog;
    private final CodeforcesApiService api;
    private final boolean initialSyncEnabled;
    private final TaskRunLog runs;
    private final Executor executor;

    public ProblemPoolService(ProblemCatalogRepository catalog, CodeforcesApiService api,
            @Value("${app.daily-problem.initial-sync-enabled:true}") boolean initialSyncEnabled,
            TaskRunLog runs, @Qualifier("opsExecutor") Executor executor) {
        this.catalog = catalog;
        this.api = api;
        this.initialSyncEnabled = initialSyncEnabled;
        this.runs = runs;
        this.executor = executor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialSyncOnStartup() {
        if (initialSyncEnabled && catalog.countProblems() == 0) sync(false);
    }

    public void ensureAvailable() {
        if (catalog.countProblems() > 0) return;
        sync(false);
        throw new BusinessException(503, "题库初始化中，请稍后重试");
    }

    void sync(boolean manual) {
        runs.submit("pool", manual, executor, () -> {
            var problems = api.fetchProblemSet();
            if (problems.isEmpty()) return new TaskRunLog.Result("FAILED", "Codeforces 未返回题目，保留原题库");
            return TaskRunLog.Result.ok("同步 " + catalog.upsertProblems(problems) + " 道题");
        });
    }
}
