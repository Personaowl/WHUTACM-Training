package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.ContestArchive.*;
import com.whut.training.domain.dto.UpcomingContestItem;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.*;
import com.whut.training.service.CodeforcesApiService.CodeforcesSubmission;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WeeklyReviewTest {
    @Autowired WeeklyActivityRepository activity;
    @Autowired ContestArchiveRepository archive;
    @Autowired CodeforcesProfileSnapshotRepository profiles;
    @Autowired UpsolvePlanRepository plans;
    @Autowired UserRepository users;
    @Autowired AuthTokenSessionRepository sessions;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    private final LocalDate week = LocalDate.of(2025,12,29);
    private final long start = week.atStartOfDay(ZoneId.of("Asia/Shanghai")).toEpochSecond();
    private final long now = start + 86400 + 300;

    private CodeforcesSubmission row(long t,String index,String verdict,Integer rating) {
        return new CodeforcesSubmission(t, 2222,index,"A task",rating,List.of("dp"),verdict,t);
    }

    private WeeklyReviewService reviews() {
        var clock = mock(TimeProvider.class);
        when(clock.today()).thenReturn(week.plusDays(1));
        when(clock.nowEpochSecond()).thenReturn(now);
        return new WeeklyReviewService(activity,archive,profiles,mock(CodeforcesProfileService.class),plans,clock,false);
    }

    @Test void distinguishesAttemptsFromAcAndComparesSameElapsedTime() {
        var u = new User(10L,"one",null,"hash",UserRole.USER);
        u.setCodeforcesHandle("cf");
        activity.save(10L,"cf", Instant.ofEpochSecond(now), List.of(
                row(start-604800,"P","OK",800),row(now-604800+1,"Q","OK",1500),
                row(start,"A","WRONG_ANSWER",1400),row(start+1,"A","OK",1400),
                row(now,"A","OK",1400),row(now-1,"B","OK",null),row(now-2,"C","WRONG_ANSWER",1800)),false);
        var report = reviews().read(u,week);
        var stats = report.practice();
        assertThat(stats.solved()).isEqualTo(2);
        assertThat(stats.accepted()).isEqualTo(3);
        assertThat(stats.attempted()).isEqualTo(3);
        assertThat(stats.submissions()).isEqualTo(5);
        assertThat(stats.days()).containsExactly(1,2,0,0,0,0,0);
        assertThat(stats.average()).isEqualTo(1400);
        assertThat(stats.difficulties()).containsExactly(0,1,0,0,1);
        assertThat(stats.tags().get(0).count()).isEqualTo(2);
        assertThat(stats.pending()).extracting(WeeklyPractice.Problem::index).containsExactly("2222C");
        assertThat(report.previous().solved()).isOne();
        u.setCodeforcesHandle("another");
        assertThat(reviews().read(u,week).practice()).isNull();
        activity.save(10L,"cf",Instant.ofEpochSecond(now+60), List.of(row(now,"C","OK",1400)),true);
        assertThat(activity.find(10L,"cf",week).truncated()).isTrue();
        assertThat(activity.find(10L,"cf",week.minusWeeks(1)).entries()).hasSize(2);
    }

    @Test void preservesMatchedResultsAfterExpiryWithoutCountingUnavailableSheetsOrOtherPlatforms() {
        var u = new User(10L,"one",null,"hash",UserRole.USER);
        u.setCodeforcesHandle("CF");
        u.setAtcoderHandle("ac");
        for (var platform : List.of("CODEFORCES","ATCODER","NOWCODER","LUOGU")) {
            var c = new UpcomingContestItem(platform,"101",platform,"",Instant.ofEpochSecond(start-3600).toString(),
                    60,"","https://example.com/");
            archive.remember(List.of(c),Instant.ofEpochSecond(now));
            var score = new Score(platform.equals("ATCODER")?"ac":"cf",7,123d,null,List.of(123d,0d),900,800,820,null);
            archive.update(c,new Snapshot(null,List.of(score,score)),now);
        }
        var missed = new UpcomingContestItem("ATCODER","abc","missing","",Instant.ofEpochSecond(start).toString(),
                60,"","https://example.com/");
        archive.remember(List.of(missed),Instant.ofEpochSecond(now));
        var data = reviews().read(u,week).contests();
        assertThat(data.races()).hasSize(2);
        assertThat(data.races()).extracting(WeeklyReviewService.Race::delta).containsOnly(20);
        assertThat(data.missing()).isOne();
        archive.expire(now+ContestArchiveRepository.WINDOW);
        assertThat(archive.ended(now)).isEmpty();
        assertThat(reviews().read(u,week).contests()).isEqualTo(data);
        u.setAtcoderHandle(null);
        u.setCodeforcesHandle("foo");
        assertThat(reviews().read(u,week).contests().races()).isEmpty();
    }

    @Test void posterIsAdminOnlyAndRestrictedToRosterAndCurrentBindings() throws Exception {
        var member = users.save(new User(null,"poster-user",null,"hash",UserRole.USER));
        var admin = users.save(new User(null,"poster-admin",null,"hash",UserRole.ADMIN));
        long epoch = Instant.now().getEpochSecond();
        for (var actor : List.of(member,admin)) {
            sessions.save(new AuthTokenSessionRepository.AuthTokenSession(actor.getId(),actor.getUsername(),
                    actor.getUsername()+"-refresh",epoch+300,epoch+300,epoch));
        }
        String path = "/api/admin/weekly-training/poster";
        mvc.perform(get(path).param("week",week.toString()).header("Authorization","Bearer poster-user"))
                .andExpect(status().isForbidden());
        jdbc.update("UPDATE users SET member_type='ACTIVE_TEAM', codeforces_handle='private_cf', atcoder_handle='private_at' WHERE id=?", member.getId());
        activity.save(member.getId(),"private_cf",Instant.ofEpochSecond(start+700000),
                List.of(row(now,"C","OK",1600),row(now+1,"C","OK",1600)),false);
        var contest = new UpcomingContestItem("ATCODER","abc123","test","",Instant.ofEpochSecond(start).toString(),
                60,"","https://atcoder.jp/");
        archive.remember(List.of(contest),Instant.ofEpochSecond(now));
        var score = new Score("PRIVATE_AT",7,null,null,List.of(),900,800,820,null);
        archive.update(contest,new Snapshot(null,List.of(score,score)),now);
        var stats = "$.data['" + member.getId() + "']";
        var result = mvc.perform(get(path).param("week",week.toString()).param("activeOnly","true")
                        .header("Authorization","Bearer poster-admin"))
                .andExpect(status().isOk()).andExpect(jsonPath(stats+".solved").value(1))
                .andExpect(jsonPath(stats+".activeDays").value(1)).andExpect(jsonPath(stats+".highest").doesNotHaveJsonPath())
                .andExpect(jsonPath(stats+".contests").value(1)).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("private_cf","private_at","A task");
        jdbc.update("UPDATE users SET codeforces_handle='new_cf' WHERE id=?",member.getId());
        assertThat(reviews().poster(week,List.of(member.getId())).get(member.getId()).solved()).isNull();
        jdbc.update("UPDATE users SET member_type='REGULAR' WHERE id=?",member.getId());
        mvc.perform(get(path).param("week",week.toString()).param("activeOnly","true")
                .header("Authorization","Bearer poster-admin")).andExpect(jsonPath(stats).doesNotExist());
    }

    @Test void onlyCurrentUserCanReadWithoutEnrollment() throws Exception {
        var user = users.save(new User(null,"review-user",null,"hash",UserRole.USER));
        long epoch = Instant.now().getEpochSecond();
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(user.getId(),"review-test","review-test-refresh",
                epoch+300,epoch+300,epoch));
        var path = "/api/weekly-training/me/review";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization","Bearer review-test").param("userId","10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.cfBound").value(false))
                .andExpect(jsonPath("$.data.contests.races").isEmpty());
        mvc.perform(get(path).header("Authorization","Bearer review-test").param("week","2099-12-31"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM weekly_training_record WHERE user_id=?",
                Integer.class,user.getId())).isZero();
    }
}
