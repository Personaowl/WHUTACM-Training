package com.whut.training.controller;

import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.AuthTokenSessionRepository;
import com.whut.training.repository.UserRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@Transactional
class AdminSystemIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired AuthTokenSessionRepository sessions;
    @Autowired MeterRegistry meters;

    @Test void historyRequiresSuperAdminAndValidatesRangeBeforeQuerying() throws Exception {
        String path = "/api/admin/system/history";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for (var role : new UserRole[]{UserRole.USER, UserRole.ADMIN}) {
            mvc.perform(get(path).header("Authorization", token(role))).andExpect(status().isForbidden());
        }
        String superAdmin = token(UserRole.SUPER_ADMIN);
        mvc.perform(get(path).param("range", "1y").header("Authorization", superAdmin))
                .andExpect(status().isBadRequest());
        mvc.perform(get(path).header("Authorization", superAdmin))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", containsString("no-store")));
        meters.timer("http.server.requests", "uri", path, "status", "503").record(40, TimeUnit.MILLISECONDS);
        mvc.perform(get("/api/admin/system").header("Authorization", superAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.memory.total").isNumber());
    }

    @Test void monitorSeparatesOperationalPollingFromBusinessRequestsAndHidesRawData() throws Exception {
        String auth = token(UserRole.SUPER_ADMIN);
        var actor = users.save(new User(null, "metrics-fixture", null, "hash", UserRole.ADMIN));
        long now = System.currentTimeMillis();
        var op = auditLog.begin(actor, "成员", "fixture-action", "fixture-target");
        auditLog.finish(op, 400, "fixture-private");
        jdbc.update("""
                INSERT INTO managed_task_run (task_key, source_type, state, started_ms, detail)
                VALUES('pool','AUTO','FAILED',?,'fixture-error'),('archive','AUTO','PARTIAL',?,'fixture-error'),
                      ('archive','AUTO','FAILED',?,'expired')
                """, now, now, now - 90_000_000);
        for (String path : new String[]{"/api/admin/system/tasks", "/api/admin/system/audit", "/api/admin/contests/sync"}) {
            meters.timer("http.server.requests", "uri", path, "method", "GET", "status", "503").record(20, TimeUnit.MILLISECONDS);
        }
        mvc.perform(get("/api/admin/system").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.api.errors").value(org.hamcrest.Matchers.lessThanOrEqualTo(1)))
                .andExpect(jsonPath("$.data.operations.workers.length()").value(6))
                .andExpect(jsonPath("$.data.operations.tasks.failed").value(1))
                .andExpect(jsonPath("$.data.operations.tasks.partial").value(1))
                .andExpect(jsonPath("$.data.operations.audit.failed").value(1))
                .andExpect(jsonPath("$.data.operations.briefingEnabled").value(false))
                .andExpect(content().string(not(containsString("fixture-"))));
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test void requiresSuperAdminAndOnlyReturnsAggregateData() throws Exception {
        String path = "/api/admin/system";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for (var role : new UserRole[]{UserRole.USER, UserRole.ADMIN}) {
            mvc.perform(get(path).header("Authorization", token(role))).andExpect(status().isForbidden());
        }
        meters.timer("http.server.requests", "uri", "/api/private-fixture", "status", "503")
                .record(45, TimeUnit.MILLISECONDS);
        mvc.perform(get(path).header("Authorization", token(UserRole.SUPER_ADMIN)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.data.gc.count").isNumber())
                .andExpect(jsonPath("$.data.gc.elapsedMs").isNumber())
                .andExpect(jsonPath("$.data.heap.used").isNumber())
                .andExpect(jsonPath("$.data.pool.max").isNumber())
                .andExpect(jsonPath("$.data.api.errors").value(1))
                .andExpect(jsonPath("$.data.cf.pending").isNumber())
                .andExpect(jsonPath("$.data.checkIns.pending").isNumber())
                .andExpect(jsonPath("$.data.checkIns.running").isNumber())
                .andExpect(jsonPath("$.data.checkIns.rejected").isNumber())
                .andExpect(jsonPath("$.data.caches[0].hits").isNumber())
                .andExpect(jsonPath("$.data.caches[2].name").value("ranking-pages"))
                .andExpect(jsonPath("$.data.caches[2].hits").isNumber())
                .andExpect(jsonPath("$.data.caches[3].name").value("ranking-total"))
                .andExpect(jsonPath("$.data.caches[4].name").value("practice-tags"))
                .andExpect(jsonPath("$.data.caches[4].misses").isNumber())
                .andExpect(jsonPath("$.data.redis.state").value("DISABLED"))
                .andExpect(jsonPath("$.data.redis.errors").value(0))
                .andExpect(jsonPath("$.data.schedules.length()").value(4))
                .andExpect(content().string(not(containsString("private-fixture"))))
                .andExpect(content().string(not(containsString("monitor-token"))));
        for (String endpoint : new String[]{"metrics", "env", "beans", "configprops"}) {
            mvc.perform(get("/actuator/" + endpoint)).andExpect(status().isNotFound());
        }
    }

    @Test void tasksRequireSuperAdminAndRejectUnregisteredKeys() throws Exception {
        String path = "/api/admin/system/tasks";
        String admin = token(UserRole.ADMIN);
        mvc.perform(get(path).header("Authorization", admin)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/daily/run").header("Authorization", admin)).andExpect(status().isForbidden());
        String root = token(UserRole.SUPER_ADMIN);
        mvc.perform(get(path).header("Authorization", root)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5));
        mvc.perform(post(path + "/bot/run").header("Authorization", root)).andExpect(status().isNotFound());
    }

    @Test void adminActionsAreTraceableButPrivateFieldsAreNeverIncluded() throws Exception {
        var member = users.save(new User(null, "private-fixture", null, "hash", UserRole.USER));
        String account = "/api/admin/users/" + member.getId();
        String audit = "/api/admin/system/audit";
        String admin = token(UserRole.ADMIN);
        String root = token(UserRole.SUPER_ADMIN);
        mvc.perform(get(audit)).andExpect(status().isUnauthorized());
        mvc.perform(get(audit).header("Authorization", admin)).andExpect(status().isForbidden());
        mvc.perform(put(account + "/member-type").header("Authorization", admin)
                .contentType("application/json").content("{\"memberType\":\"ACTIVE_TEAM\"}")).andExpect(status().isOk());
        mvc.perform(patch(account + "/school-profile").header("Authorization", admin)
                .contentType("application/json").content("{\"realName\":\"PrivateName\",\"college\":\"PrivateSchool\"}"))
                .andExpect(status().isOk());
        mvc.perform(put(account + "/member-type").header("Authorization", admin)
                .contentType("application/json").content("{\"memberType\":\"PrivateValue\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(audit).header("Authorization", root).param("category", "成员")
                        .param("actor", admin.substring(admin.lastIndexOf('-') + 1)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.data.entries.length()").value(3))
                .andExpect(jsonPath("$.data.entries[0].status").value(400))
                .andExpect(jsonPath("$.data.entries[1].summary").value("姓名已填写；学院已填写"))
                .andExpect(jsonPath("$.data.entries[2].summary").value("身份：REGULAR → ACTIVE_TEAM"))
                .andExpect(jsonPath("$.data.entries[2].target").value("用户 #" + member.getId()))
                .andExpect(content().string(not(containsString("Private"))))
                .andExpect(content().string(not(containsString("monitor-token"))));
    }

    @Test void weeklyDownloadIsAuditedWithoutWorkbookContents() throws Exception {
        String admin = token(UserRole.ADMIN);
        mvc.perform(get("/api/admin/training-dashboard/weekly-export").param("week", "2026-12-30")
                        .header("Authorization", admin))
                .andExpect(status().isOk());
        var rows = auditLog.read("训练", null, null, null).entries();
        org.assertj.core.api.Assertions.assertThat(rows.get(0).action()).isEqualTo("导出周训练");
        org.assertj.core.api.Assertions.assertThat(rows.get(0).target()).isEqualTo("2026-12-28");
        org.assertj.core.api.Assertions.assertThat(rows.get(0).summary()).isEqualTo("请求成功");
    }

    @Test void auditPaginatesByIdAndFiltersByActorAndDay() {
        var actor = users.save(new User(null, "audit-test", null, "hash", UserRole.ADMIN));
        for (int i = 0; i < 26; i++) {
            var operation = auditLog.begin(actor, "训练", "测试", "#" + i);
            auditLog.finish(operation, 200, "完成");
        }
        var first = auditLog.read("训练", actor.getId(), null, null);
        org.assertj.core.api.Assertions.assertThat(first.more()).isTrue();
        var last = first.entries().get(24);
        var date = Instant.ofEpochMilli(last.created()).atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalDate();
        var second = auditLog.read(null, actor.getId(), date, last.id());
        org.assertj.core.api.Assertions.assertThat(second.entries()).hasSize(1);
        org.assertj.core.api.Assertions.assertThat(second.entries().get(0).target()).isEqualTo("#0");
        org.assertj.core.api.Assertions.assertThat(auditLog.read(null, actor.getId(), date.minusDays(1), null).entries()).isEmpty();
    }

    @Autowired com.whut.training.service.AdminAudit auditLog;

    private String token(UserRole role) {
        var user = users.save(new User(null, "monitor" + role, null, "hash", role));
        long now = Instant.now().getEpochSecond();
        String value = "monitor-token-" + user.getId();
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(
                user.getId(), value, value + "-refresh", now + 300, now + 300, now));
        return "Bearer " + value;
    }
}
