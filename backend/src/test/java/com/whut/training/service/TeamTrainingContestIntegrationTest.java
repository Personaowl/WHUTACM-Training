package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.TeamTrainingContest;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.AuthTokenSessionRepository;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TeamTrainingContestIntegrationTest {
    private static final String API = "/api/team-training-contests";
    private static final String CONTEST = "https://codeforces.com/contests/123456";
    private static final String INVITE = "https://codeforces.com/contestInvitation/example-test-only";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired AuthTokenSessionRepository sessions;
    @Autowired TeamTrainingContestService service;
    @Autowired JdbcTemplate jdbc;

    private User user(String label, UserRole role, MemberType type) {
        var user = new User(null, "training-contest-test-" + label, null, "irrelevant-test-hash", role);
        user.setMemberType(type);
        return users.save(user);
    }

    private String token(User user) {
        long now = Instant.now().getEpochSecond();
        String token = "team-training-access-" + user.getId();
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(
                user.getId(), token, "team-training-refresh-" + user.getId(), now + 3600, now + 7200, now));
        return "Bearer " + token;
    }

    private String draft(String contest, String invite) throws Exception {
        return json.writeValueAsString(new TeamTrainingContest.Draft("队内练习", contest, invite));
    }

    private ResultActions create(String auth, String body) throws Exception {
        return mvc.perform(post(API).header("Authorization", auth).contentType("application/json").content(body));
    }

    @Test void loggedInMembersCanSeeNewAndPreviouslyRestrictedContests() throws Exception {
        var admin = token(user("admin", UserRole.ADMIN, MemberType.REGULAR));
        var ordinary = token(user("regular", UserRole.USER, MemberType.REGULAR));
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        create(ordinary, draft(CONTEST, INVITE)).andExpect(status().isForbidden());
        create(admin, draft(CONTEST, INVITE)).andExpect(status().isOk());
        mvc.perform(get(API).header("Authorization", ordinary)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].invitationUrl").value(INVITE));
        jdbc.update("UPDATE team_training_contest SET team_only = 1, note = 'old note', starts_at_seconds = 12345 WHERE contest_id = ?",
                "123456");
        mvc.perform(get(API).header("Authorization", ordinary)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.items[0].invitationUrl").value(INVITE))
                .andExpect(jsonPath("$.data.items[0].contestUrl").value(CONTEST))
                .andExpect(jsonPath("$.data.items[0].startsAtSeconds").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].note").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].teamOnly").doesNotExist());
    }

    @Test void administratorsCanPublishEditAndRemoveButMembersCannotWrite() throws Exception {
        var admin = user("super", UserRole.SUPER_ADMIN, MemberType.REGULAR);
        String auth = token(admin);
        String ordinary = token(user("reader", UserRole.USER, MemberType.REGULAR));
        create(auth, draft(CONTEST, INVITE)).andExpect(status().isOk());
        long id = service.list(admin, 1).items().get(0).id();
        var updated = draft("https://www.codeforces.com/contest/123456/", INVITE + "-updated");
        mvc.perform(put(API + "/" + id).header("Authorization", ordinary).contentType("application/json").content(updated))
                .andExpect(status().isForbidden());
        mvc.perform(delete(API + "/" + id).header("Authorization", ordinary)).andExpect(status().isForbidden());
        mvc.perform(put(API + "/" + id).header("Authorization", auth).contentType("application/json").content(updated))
                .andExpect(status().isOk());
        mvc.perform(get(API).header("Authorization", ordinary)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].invitationUrl").value(INVITE + "-updated"))
                .andExpect(jsonPath("$.data.items[0].contestUrl").value("https://codeforces.com/contest/123456"));
        create(auth, draft(CONTEST, INVITE)).andExpect(status().isConflict());
        mvc.perform(delete(API + "/" + id).header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(delete(API + "/" + id).header("Authorization", auth)).andExpect(status().isNotFound());
        assertThat(service.list(admin, 1).items()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://codeforces.com/contestInvitation/example",
            "https://codeforces.com.example.test/contestInvitation/example",
            "https://codeforces.com@evil.example/contestInvitation/example",
            "https://evil.example@codeforces.com/contestInvitation/example",
            "https://codeforces.com:1234/contestInvitation/example",
            "https://codeforces.com/contest/123456",
            "https://codeforces.com/contestInvitation/%2e%2e",
            "https://codeforces.com/contestInvitation/example?next=https://example.test"
    })
    void unsafeOrSwappedInvitationLinksAreRejected(String badInvite) throws Exception {
        var auth = token(user("links", UserRole.ADMIN, MemberType.REGULAR));
        create(auth, draft(CONTEST, badInvite)).andExpect(status().isBadRequest());
    }

    @Test void bothLinksAreRequiredAndContestLinkMustPointToAnEvent() throws Exception {
        var auth = token(user("validation", UserRole.ADMIN, MemberType.REGULAR));
        create(auth, draft(INVITE, INVITE)).andExpect(status().isBadRequest());
        create(auth, draft("", INVITE)).andExpect(status().isBadRequest());
        create(auth, draft(CONTEST, "")).andExpect(status().isBadRequest());
        create(auth, draft("https://codeforces.com/gym/123456", INVITE))
                .andExpect(status().isOk());
    }
}
