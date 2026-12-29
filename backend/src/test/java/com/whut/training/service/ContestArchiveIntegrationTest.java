package com.whut.training.service;

import com.whut.training.domain.dto.ContestArchive.*;
import com.whut.training.domain.dto.UpcomingContestItem;
import com.whut.training.domain.dto.UpsolvePlanRequest;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.ContestArchiveRepository;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@Transactional
class ContestArchiveIntegrationTest {
    @Autowired ContestArchiveRepository archive;
    @Autowired ContestArchiveService service;
    @Autowired UserRepository users;
    @Autowired UpsolvePlanService plans;
    @Autowired JdbcTemplate jdbc;
    @Autowired TaskRunLog runs;

    private UpcomingContestItem item(String id, long end) {
        return new UpcomingContestItem("CODEFORCES", id, "Contest", "CF",
                Instant.ofEpochSecond(end - 7200).toString(), 120, "-", "https://codeforces.com/contest/" + id);
    }

    @Test void followsEndTimeAndRetainsPlansOnExpiry() {
        long now = Instant.now().getEpochSecond();
        var contest = item("10001",now - 60);
        var member = users.save(new User(null, "archive-user", null, "password", UserRole.USER));
        jdbc.update("UPDATE users SET codeforces_handle='Me' WHERE id=?", member.getId());
        var task = new Problem("B", "Test", contest.url() + "/problem/B", 1500, 1000d);
        var row = new Score("me", 47, 500d, null, List.of(500d), null, null, null, null);
        archive.remember(List.of(contest, item("10002", now+1000), item("10003", now-14*86400)), Instant.ofEpochSecond(now));
        archive.update(contest, new Snapshot(List.of(task),List.of(row)), now);
        archive.remember(List.of(contest), Instant.now());
        archive.update(contest, new Snapshot(null,null), now);
        assertThat(archive.ended(now)).containsExactly(contest);
        var plan = plans.save(member.getId(), null, new UpsolvePlanRequest(task.link(),task.title(),null));
        var detail = service.detail("CODEFORCES",contest.contestId(),member.getId());
        assertThat(detail.plans()).containsEntry("B", false);
        assertThat(detail.rows()).hasSize(1);
        assertThat(detail.problems()).containsExactly(task);
        assertThat(service.detail("CODEFORCES",contest.contestId(),-1).plans()).isEmpty();
        jdbc.update("UPDATE users SET codeforces_handle=NULL WHERE id=?", member.getId());
        assertThat(service.detail("CODEFORCES",contest.contestId(),member.getId()).rows()).isEmpty();
        archive.expire(now+14*86400);
        assertThat(archive.find("CODEFORCES", contest.contestId(), now)).isEmpty();
        assertThat(plans.list(member.getId(),false,1,20).items()).containsExactly(plan);
    }

    @Test void previouslyStoredScoresRemainReadableBeforeNextSync() {
        var now = Instant.now();
        archive.remember(List.of(item("10006",now.getEpochSecond()-120)),now);
        jdbc.update("UPDATE contest_archive SET results_json=?, problems_json=? WHERE contest_id='10006'",
                "[{\"handle\":\"test\",\"rank\":5,\"scores\":[490]}]",
                "[{\"index\":\"A\",\"title\":\"Name\",\"link\":\"https://codeforces.com/contest/10006/problem/A\"}]");
        var data = archive.find("CODEFORCES","10006",now.getEpochSecond()).orElseThrow();
        assertThat(data.problems().get(0).maxPoints()).isNull();
        assertThat(data.results().get(0).problemResults()).isNull();
        assertThat(data.results().get(0).scores()).containsExactly(490d);
    }

    @Test void manualSyncForcesFreshSchedulesBeforeAllRecentDetailsAndRejectsOverlap() throws Exception {
        var time = Instant.now();
        var c = item("10005", time.getEpochSecond()-600);
        var schedules = mock(ContestService.class);
        when(schedules.refreshSchedules()).thenAnswer(call -> {
            archive.remember(List.of(c), time);
            archive.update(c, new Snapshot(List.of(new Problem("A","test", c.url()+"/problem/A",null,null)), List.of()), time.getEpochSecond());
            return List.of("LUOGU");
        });
        var client = mock(PublicContestClient.class);
        when(client.fetch(eq("CODEFORCES"),eq("10005"),anySet())).thenThrow(new java.io.IOException());
        var tasks = new java.util.ArrayDeque<Runnable>();
        var job = new ContestArchiveJob(archive,client,tasks::add,schedules,true,runs);
        job.schedule();
        assertThat(job.status().phase()).isEqualTo("AUTO");
        assertThatThrownBy(job::syncNow).isInstanceOf(com.whut.training.exception.BusinessException.class);
        tasks.remove().run();
        assertThat(job.status().phase()).isEqualTo("IDLE");
        assertThat(job.syncNow().phase()).isEqualTo("SCHEDULES");
        assertThatThrownBy(job::syncNow).isInstanceOf(com.whut.training.exception.BusinessException.class);
        job.schedule();
        assertThat(tasks).hasSize(1);
        tasks.remove().run();
        assertThat(runs.history("archive").get(0).state()).isEqualTo("PARTIAL");
        assertThat(job.status()).isEqualTo(new ContestArchiveJob.Status("DONE",1,1,1,List.of("LUOGU")));
        verify(client).fetch(eq("CODEFORCES"),eq("10005"),anySet());
        assertThat(service.detail("CODEFORCES","10005",-1).problems()).hasSize(1);
    }

    @Test void catchUpThenOnceAtFiveShanghaiEvenAfterRestart() throws Exception {
        var time = Instant.parse("2026-12-20T20:52:00Z");
        var c = item("10004",time.getEpochSecond()-600);
        archive.remember(List.of(c),time);
        var client = mock(PublicContestClient.class);
        when(client.fetch(eq("CODEFORCES"),eq("10004"),anySet()))
                .thenReturn(new Snapshot(List.of(new Problem("A","test", c.url()+"/problem/A",null,null)), List.of()));
        var job = new ContestArchiveJob(archive,client,Runnable::run,mock(ContestService.class),true,runs);
        job.refresh(time,false);
        job.refresh(time.plusSeconds(100),false);
        job.refresh(time.plusSeconds(480),false);
        job.refresh(time.plusSeconds(3600),false);
        verify(client,times(2)).fetch(eq("CODEFORCES"),eq("10004"),anySet());
    }
}
