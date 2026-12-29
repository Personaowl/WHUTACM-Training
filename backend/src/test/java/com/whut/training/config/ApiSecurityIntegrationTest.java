package com.whut.training.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.context.UserContext;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.AuthTokenSessionRepository;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.cors.allowed-origins=https://training.example")
@AutoConfigureMockMvc
@Transactional
class ApiSecurityIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired UserRepository users;
    @Autowired AuthTokenSessionRepository sessions;

    @Test void registrationLoginRefreshAndLogoutUseExistingHeadersWithoutHttpSessions() throws Exception {
        String account = """
                {"username":"security-roundtrip","displayName":"Tester","password":"sample-password"}
                """;
        mvc.perform(post("/api/users/register").contentType("application/json").content(account))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.password").doesNotExist());
        var first = data(mvc.perform(post("/api/auth/login").contentType("application/json").content(account)));
        String path = "/api/users/" + users.findByUsername("security-roundtrip").orElseThrow().getId();
        String initial = "Bearer " + first.required("accessToken").asText();
        String refresh = first.required("refreshToken").asText();
        mvc.perform(get(path).header("Authorization", initial)).andExpect(status().isOk());
        assertThat(UserContext.getCurrentUser()).isNull();
        var second = data(mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer stale")
                .header("X-Refresh-Token", refresh)));
        mvc.perform(get(path).header("Authorization", initial)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").header("X-Refresh-Token", refresh)).andExpect(status().isUnauthorized());
        String renewed = "Bearer " + second.required("accessToken").asText();
        mvc.perform(get(path).header("Authorization", renewed)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").header("X-Refresh-Token", second.required("refreshToken").asText()))
                .andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization", renewed)).andExpect(status().isUnauthorized());
    }

    @Test void tokenTracksRoleChangesAndMembershipCannotGrantAdminRights() throws Exception {
        var user = new User(null, "security-role", null, "hash", UserRole.USER);
        user.setMemberType(MemberType.ACTIVE_TEAM);
        Long id = users.save(user).getId();
        String token = issue(id, 300);
        mvc.perform(get("/api/home").param("access_token", token.substring(7))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/home").cookie(new jakarta.servlet.http.Cookie("access_token", token.substring(7))))
                .andExpect(status().isUnauthorized());
        // The request body is deliberately absent. Denial must precede MVC argument handling.
        mvc.perform(post("/api/admin/users").header("Authorization", token))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
        mvc.perform(get("/api/roles").header("Authorization", token)).andExpect(status().isForbidden());
        users.updateRole(id, "ADMIN");
        mvc.perform(get("/api/roles").header("Authorization", token)).andExpect(status().isOk());
        mvc.perform(put("/api/admin/users/1/role").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/users/1/reset-password").header("Authorization", token))
                .andExpect(status().isForbidden());
        users.updateRole(id, "SUPER_ADMIN");
        mvc.perform(put("/api/admin/users/1/role").header("Authorization", token)).andExpect(status().isBadRequest());
        users.updateRole(id, "USER");
        mvc.perform(get("/api/admin/users").header("Authorization", token)).andExpect(status().isForbidden());
        assertThat(UserContext.getCurrentUser()).isNull();
    }

    @Test void invalidExpiredAndMissingTokensReturnJsonWithoutRedirectOrSession() throws Exception {
        Long id = users.save(new User(null, "security-expired", null, "hash", UserRole.USER)).getId();
        for (String token : new String[]{"Basic invalid", "Bearer invalid token", issue(id, -10)}) {
            mvc.perform(get("/api/home").header("Authorization", token))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401))
                    .andExpect(header().string("WWW-Authenticate", "Bearer"))
                    .andExpect(header().string("Cache-Control", containsString("no-store")))
                    .andExpect(header().doesNotExist("Location")).andExpect(header().doesNotExist("Set-Cookie"));
        }
        mvc.perform(get("/api/home")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/health").header("Authorization", "Bearer stale")).andExpect(status().isOk());
        mvc.perform(post("/api/health")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/future")).andExpect(status().isUnauthorized());
    }

    @Test void preflightUsesTheConfiguredAllowlistBeforeAuthentication() throws Exception {
        mvc.perform(options("/api/admin/users").header("Origin", "https://training.example")
                .header("Access-Control-Request-Method", "GET").header("Access-Control-Request-Headers", "Authorization"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "https://training.example"));
        mvc.perform(options("/api/admin/users").header("Origin", "https://other.example")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().isForbidden());
    }

    private String issue(Long id, int lifetime) {
        long now = Instant.now().getEpochSecond();
        String value = "security-" + id;
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(id, value, value + "-refresh",
                now + lifetime, now + 600, now - 100));
        return "Bearer " + value;
    }

    private JsonNode data(ResultActions actions) throws Exception {
        var result = actions.andExpect(status().isOk()).andExpect(header().doesNotExist("Set-Cookie")).andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
        return mapper.readTree(result.getResponse().getContentAsByteArray()).required("data");
    }
}
