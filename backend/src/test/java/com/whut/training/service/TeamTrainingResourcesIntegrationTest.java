package com.whut.training.service;

import com.whut.training.domain.dto.TeamTrainingContest;
import com.whut.training.domain.dto.TeamTrainingResources;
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
                List.of(new TeamTrainingResources.Row(2, 1, List.of("CaseSensitive"), List.of(1.0)),
                        new TeamTrainingResources.Row(3, 1, List.of("OtherHandle"), List.of(1.0))));
        when(upstream.configured()).thenReturn(true);
        when(upstream.fetch("123456", Set.of("casesensitive", "otherhandle"))).thenReturn(saved)
                .thenThrow(new BusinessException(502, "模拟 CF 不可用"));
        mvc.perform(post(path + "/standings/sync").header("Authorization", activeToken)).andExpect(status().isForbidden());
        mvc.perform(get(path + "/resources")).andExpect(status().isUnauthorized());
        mvc.perform(post(path + "/standings/sync").header("Authorization", adminToken)).andExpect(status().isOk());
        mvc.perform(post(path + "/standings/sync").header("Authorization", adminToken)).andExpect(status().isBadGateway());
        mvc.perform(get(path + "/resources").header("Authorization", activeToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.syncConfigured").value(false))
                .andExpect(jsonPath("$.data.standings.rows[0].rank").value(2))
                .andExpect(jsonPath("$.data.standings.rows[0].handles[0]").value("CaseSensitive"))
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
                file("../example.md", "text"), file("empty.txt", ""), file("binary.txt", "\u0000text"))) {
            mvc.perform(multipart(path).file(bad).header("Authorization", auth)).andExpect(status().isBadRequest());
        }
        mvc.perform(multipart(path).file(new MockMultipartFile("file", "oversize.txt", "text/plain", new byte[900 * 1024 + 1]))
                .header("Authorization", auth)).andExpect(status().isPayloadTooLarge());
    }

    @Test void finishedOfficialJsonCanBeImportedWithoutAnyRemoteCall() throws Exception {
        var admin = user("importer", UserRole.ADMIN, MemberType.REGULAR, null);
        var active = user("import-member", UserRole.USER, MemberType.ACTIVE_TEAM, "Owl");
        String path = API + contest(admin, "523456");
        String response = """
                {"status":"OK","result":{"contest":{"id":523456,"phase":"FINISHED"},
                  "problems":[{"index":"A","name":"Test"}],
                  "rows":[{"party":{"participantType":"CONTESTANT","members":[{"handle":"owl"},{"handle":"Unbound"}]},
                           "rank":3,"points":0.75,"problemResults":[{"points":0.75}]},
                          {"party":{"participantType":"VIRTUAL","members":[{"handle":"owl"}]},
                           "rank":1,"points":1,"problemResults":[{"points":1}]}]}}
                """;
        var file = file("standings.json", response);
        mvc.perform(multipart(path + "/standings/import").file(file).header("Authorization", token(active)))
                .andExpect(status().isForbidden());
        String auth = token(admin);
        mvc.perform(multipart(path + "/standings/import").file(file("wrong.json", response.replace("523456", "523457")))
                .header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(multipart(path + "/standings/import").file(file).header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(get(path + "/resources").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.standings.rows.length()").value(1))
                .andExpect(jsonPath("$.data.standings.rows[0].rank").value(3))
                .andExpect(jsonPath("$.data.standings.rows[0].handles.length()").value(1))
                .andExpect(jsonPath("$.data.standings.rows[0].problemPoints[0]").value(0.75));
        verify(upstream, never()).fetch(anyString(), anySet());
    }

    @Test void attendanceUsesCurrentRosterAndDoesNotCountUnmatchedMembersAsCompleted() throws Exception {
        var admin = user("attendance-admin", UserRole.ADMIN, MemberType.REGULAR, null);
        user("zero", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamZero");
        var active = user("complete", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamOne");
        user("absent", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamAbsent");
        user("unbound", UserRole.USER, MemberType.ACTIVE_TEAM, null);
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
                  "rows":[{"party":{"participantType":"CONTESTANT","members":[{"handle":"teamone"},{"handle":"Unrelated"}]},
                           "rank":3,"points":0.25,"problemResults":[{"points":0.25}]},
                          {"party":{"participantType":"CONTESTANT","members":[{"handle":"TeamZero"}]},
                           "rank":4,"points":0,"problemResults":[{"points":0}]},
                          {"party":{"participantType":"CONTESTANT","members":[{"handle":"TeamOther"}]},
                           "rank":5,"points":0,"problemResults":[{"points":0}]}]}}
                """;
        mvc.perform(multipart(path + "/standings/import").file(file("standings.json", response)).header("Authorization", auth))
                .andExpect(status().isOk());
        user("new-binding", UserRole.USER, MemberType.ACTIVE_TEAM, "TeamLate");
        mvc.perform(get(path + "/attendance").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.members.length()").value(5))
                .andExpect(jsonPath("$.data.members[*].status", org.hamcrest.Matchers.contains(
                        "COMPLETED", "NO_POINTS", "NO_RECORD", "NOT_BOUND", "NOT_COVERED")))
                .andExpect(jsonPath("$.data.members[0].rank").value(3));
        mvc.perform(get(path + "/resources").header("Authorization", memberToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.memberNames.teamone").value("training-resource-complete"))
                .andExpect(jsonPath("$.data.standings.rows[0].handles.length()").value(1))
                .andExpect(jsonPath("$.data.standings.rows.length()").value(3));
        active.setCodeforcesHandle(null);
        users.save(active);
        mvc.perform(get(path + "/resources").header("Authorization", memberToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.memberNames.teamone").doesNotExist())
                .andExpect(jsonPath("$.data.standings.rows.length()").value(2));
    }
}
