package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.TeamTrainingContest;
import com.whut.training.domain.dto.TeamTrainingResources;
import com.whut.training.domain.dto.TeamTrainingResources.ParticipantType;
import com.whut.training.domain.dto.TeamTrainingResources.Practice;
import com.whut.training.domain.dto.TeamTrainingResources.PracticeStatus;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.AuthTokenSessionRepository;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TeamTrainingResourcesIntegrationTest {
    private static final String API = "/api/team-training-contests/";
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired AuthTokenSessionRepository sessions;
    @Autowired TeamTrainingContestService contests;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @MockBean CodeforcesTrainingStandingsClient upstream;

    private User user(String name, UserRole role, MemberType type, String handle) {
        var user = new User(null, "training-resource-" + name, null, "test", role);
        user.setCodeforcesHandle(handle);
        user.setMemberType(type);
        return users.save(user);
    }

    private String token(User user) {
        long now = Instant.now().getEpochSecond();
        String access = "training-resources-access-" + user.getId();
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(
                user.getId(), access, access + "-refresh", now + 3600, now + 3600, now));
        return "Bearer " + access;
    }

    private long contest(User admin, String id) {
        contests.save(admin, null, new TeamTrainingContest.Draft("Practice",
                "https://codeforces.com/contests/" + id,
                "https://codeforces.com/contestInvitation/fixture-only"));
        return contests.list(admin, 1).items().get(0).id();
    }

    private static MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content.getBytes(StandardCharsets.UTF_8));
    }

    @Test void syncIsAdminOnlyMatchesBoundMembersAndKeepsTheSnapshotOnFailure() throws Exception {
        var admin = user("admin", UserRole.ADMIN, MemberType.REGULAR, null);
        var active = user("active", UserRole.USER, MemberType.ACTIVE_TEAM, "CaseSensitive");
        var ordinary = user("ordinary", UserRole.USER, MemberType.REGULAR, "OtherHandle");
        long id = contest(admin, "123456");
        jdbc.update("UPDATE team_training_contest SET team_only = 1 WHERE id = ?", id);
        String path = API + id;
        String adminToken = token(admin);
        String activeToken = token(active);
        var saved = new TeamTrainingResources.Standings(123L, List.of(new TeamTrainingResources.Problem("A", "Example")),
                List.of(new TeamTrainingResources.Row(2, 1, List.of("CaseSensitive"), List.of(1.0), ParticipantType.CONTESTANT, 31,
                                List.of(new TeamTrainingResources.ProblemResult(1, 660, true))),
                        new TeamTrainingResources.Row(3, 1, List.of("OtherHandle"), List.of(1.0), ParticipantType.CONTESTANT, 33,
                                List.of(new TeamTrainingResources.ProblemResult(0, 1980, true)))), "ICPC", false, 2000L);
        when(upstream.configured()).thenReturn(true);
        when(upstream.fetch("123456", Set.of("casesensitive", "otherhandle"))).thenReturn(saved)
                .thenThrow(new BusinessException(502, "模拟 CF 不可用"));
        when(upstream.fetchPractice("123456", saved)).thenReturn(
                new Practice(PracticeStatus.PARTIAL, Map.of("casesensitive", List.of("A"))));
        mvc.perform(post(path + "/standings/sync").header("Authorization", activeToken)).andExpect(status().isForbidden());
        mvc.perform(get(path + "/resources")).andExpect(status().isUnauthorized());
        mvc.perform(post(path + "/standings/sync").header("Authorization", adminToken)).andExpect(status().isOk());
        mvc.perform(post(path + "/standings/sync").header("Authorization", adminToken)).andExpect(status().isBadGateway());
        mvc.perform(get(path + "/resources").header("Authorization", activeToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.syncConfigured").value(false))
                .andExpect(jsonPath("$.data.icpcStatus").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.practice.status").value("PARTIAL"))
                .andExpect(jsonPath("$.data.practice.solvedByHandle.casesensitive[0]").value("A"))
                .andExpect(jsonPath("$.data.standings.rows[0].rank").value(2))
                .andExpect(jsonPath("$.data.standings.rows[0].handles[0]").value("CaseSensitive"))
                .andExpect(jsonPath("$.data.standings.rows[0].penalty").value(31))
                .andExpect(jsonPath("$.data.standings.rows[0].problemResults[0].rejectedAttempts").value(1))
                .andExpect(jsonPath("$.data.standings.rows[0].problemResults[0].bestSubmissionTimeSeconds").value(660))
                .andExpect(jsonPath("$.data.standings.rows[0].problemPoints[0]").value(1.0));
        mvc.perform(get(path + "/resources").header("Authorization", token(ordinary))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.standings.rows[1].handles[0]").value("OtherHandle"));
        verify(upstream, times(2)).fetch("123456", Set.of("casesensitive", "otherhandle"));
    }

    @Test void attachmentsAreScopedToTheEventAndDownloadableByLoggedInMembers() throws Exception {
        var admin = user("manager", UserRole.ADMIN, MemberType.REGULAR, null);
        String owner = token(admin);
        String teammate = token(user("teammate", UserRole.USER, MemberType.ACTIVE_TEAM, null));
        String regular = token(user("outside", UserRole.USER, MemberType.REGULAR, null));
        String path = API + contest(admin, "323456");
        String otherPath = API + contest(admin, "323457");
        var editorial = file("A-题解.md", "# 双指针\n");
        mvc.perform(multipart(path + "/editorials").file(editorial).header("Authorization", regular))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(path + "/editorials").file(editorial).header("Authorization", teammate))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(path + "/editorials").file(editorial).header("Authorization", owner))
                .andExpect(status().isOk());
        var listing = mvc.perform(get(path + "/resources").header("Authorization", teammate))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.editorials[0].fileName").value("A-题解.md"))
                .andExpect(jsonPath("$.data.editorials[0].canRemove").value(false)).andReturn();
        long fileId = com.jayway.jsonpath.JsonPath.parse(listing.getResponse().getContentAsString())
                .read("$.data.editorials[0].id", Long.class);
        String download = "/editorials/" + fileId + "/download";
        mvc.perform(get(path + download)).andExpect(status().isUnauthorized());
        mvc.perform(get(path + download).header("Authorization", regular)).andExpect(status().isOk())
                .andExpect(content().bytes(editorial.getBytes()));
        mvc.perform(get(otherPath + download).header("Authorization", teammate)).andExpect(status().isNotFound());
        mvc.perform(get(path + download).header("Authorization", teammate)).andExpect(status().isOk())
                .andExpect(content().contentType("application/octet-stream"))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().bytes(editorial.getBytes()));
        mvc.perform(delete(path + "/editorials/" + fileId).header("Authorization", teammate)).andExpect(status().isForbidden());
        mvc.perform(delete(path + "/editorials/" + fileId).header("Authorization", owner)).andExpect(status().isOk());
        mvc.perform(get(path + download).header("Authorization", teammate)).andExpect(status().isNotFound());
    }

    @Test void invalidAttachmentsAreRejectedBeforeSaving() throws Exception {
        var admin = user("files", UserRole.ADMIN, MemberType.REGULAR, null);
        String auth = token(admin);
        String path = API + contest(admin, "423456") + "/editorials";
        for (var bad : List.of(file("wrong.pdf", "not a PDF"), file("page.html", "text"),
                file("../example.md", "text"), file("unsupported.txt", "正文"), file("empty.md", ""), file("binary.md", "\u0000text"))) {
            mvc.perform(multipart(path).file(bad).header("Authorization", auth)).andExpect(status().isBadRequest());
        }
        mvc.perform(multipart(path).file(new MockMultipartFile("file", "oversize.md", "text/plain", new byte[900 * 1024 + 1]))
                .header("Authorization", auth)).andExpect(status().isPayloadTooLarge());
        mvc.perform(multipart(path).file(file("editorial.markdown", "# 解法")).header("Authorization", auth))
                .andExpect(status().isOk());
    }

    @Test void olderSnapshotsWithoutParticipantTypeRemainReadable() throws Exception {
        var admin = user("legacy-admin", UserRole.ADMIN, MemberType.REGULAR, null);
        var member = user("legacy-member", UserRole.USER, MemberType.ACTIVE_TEAM, "Owl");
        long id = contest(admin, "523456");
        jdbc.update("INSERT INTO team_training_standings (training_id, synced_at_seconds, payload_json) VALUES (?, ?, ?)",
                id, 123L, """
                {"syncedAtSeconds":123,"problems":[{"index":"A","name":"Test"}],
                 "rows":[{"rank":3,"points":0.75,"handles":["owl"],"problemPoints":[0.75]}]}
                """);
        mvc.perform(get(API + id + "/resources").header("Authorization", token(member))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icpcStatus").value("RESYNC_REQUIRED"))
                .andExpect(jsonPath("$.data.standings.rows[0].rank").value(3))
                .andExpect(jsonPath("$.data.standings.rows[0].participantType").value("CONTESTANT"));
    }

    @Test void syncDisplaysUnofficialScoresAndAttendanceStillUsesOfficialResults() throws Exception {
        var admin = user("attendance-admin", UserRole.ADMIN, MemberType.REGULAR, null);
        user("zero", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamZero");
        var active = user("complete", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamOne");
        user("absent", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamAbsent");
        user("unbound", UserRole.USER, MemberType.ACTIVE_TEAM, null);
        user("unofficial", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamUnofficial");
        user("ordinary-scorer", UserRole.USER, MemberType.REGULAR, "TeamOther");
        String path = API + contest(admin, "523499");
        String auth = token(admin);
        String memberToken = token(active);
        mvc.perform(get(path + "/attendance").header("Authorization", memberToken)).andExpect(status().isForbidden());
        mvc.perform(get(path + "/attendance").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.members[*].status", org.hamcrest.Matchers.hasItems("NOT_BOUND", "NOT_SYNCED")));
        String response = """
                {"status":"OK","result":{"contest":{"id":523499,"phase":"FINISHED"},
                  "problems":[{"index":"A","name":"Example"}],
                  "rows":[{"party":{"participantType":"VIRTUAL","members":[{"handle":"teamone"}]},
                           "rank":1,"points":1,"problemResults":[{"points":1}]},
                          {"party":{"participantType":"OUT_OF_COMPETITION","members":[{"handle":"TeamUnofficial"}]},
                           "rank":0,"points":1,"problemResults":[{"points":1}]},
                          {"party":{"participantType":"MANAGER","members":[{"handle":"TeamAbsent"}]},
                           "rank":2,"points":1,"problemResults":[{"points":1}]},
                          {"party":{"participantType":"CONTESTANT","members":[{"handle":"teamone"},{"handle":"Unrelated"}]},
                           "rank":3,"points":0.25,"problemResults":[{"points":0.25}]},
                          {"party":{"participantType":"CONTESTANT","members":[{"handle":"TeamZero"}]},
                           "rank":4,"points":0,"problemResults":[{"points":0}]},
                          {"party":{"participantType":"CONTESTANT","members":[{"handle":"TeamOther"}]},
                           "rank":5,"points":0,"problemResults":[{"points":0}]}]}}
                """;
        var responseNode = json.readTree(response);
        when(upstream.fetch(eq("523499"), anySet())).thenAnswer(call ->
                CodeforcesTrainingStandingsClient.parse(responseNode, "523499", call.getArgument(1), 123L));
        mvc.perform(post(path + "/standings/sync").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.matchedRows").value(5));
        user("new-binding", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamLate");
        mvc.perform(get(path + "/attendance").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.members.length()").value(6))
                .andExpect(jsonPath("$.data.members[*].status", org.hamcrest.Matchers.contains(
                        "PARTICIPATED", "PARTICIPATED", "NO_RECORD", "NOT_BOUND", "PARTICIPATED", "NOT_COVERED")))
                .andExpect(jsonPath("$.data.members[0].rank").value(1));
        mvc.perform(get(path + "/resources").header("Authorization", memberToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.memberNames.teamone").value("training-resource-complete"))
                .andExpect(jsonPath("$.data.standings.rows[0].handles.length()").value(1))
                .andExpect(jsonPath("$.data.standings.rows[0].participantType").value("VIRTUAL"))
                .andExpect(jsonPath("$.data.standings.rows[1].participantType").value("OUT_OF_COMPETITION"))
                .andExpect(jsonPath("$.data.standings.rows[1].rank").doesNotExist())
                .andExpect(jsonPath("$.data.icpcStatus").value("NOT_ICPC"))
                .andExpect(jsonPath("$.data.standings.rows.length()").value(5));
        active.setCodeforcesHandle(null);
        users.save(active);
        mvc.perform(get(path + "/resources").header("Authorization", memberToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.memberNames.teamone").doesNotExist())
                .andExpect(jsonPath("$.data.standings.rows.length()").value(3));
    }
}
