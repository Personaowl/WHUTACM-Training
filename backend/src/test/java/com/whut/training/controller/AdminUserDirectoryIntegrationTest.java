package com.whut.training.controller;

import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.AuthTokenSessionRepository;
import com.whut.training.repository.PlatformBindingRepository;
import com.whut.training.repository.PlatformStatisticsSnapshotRepository;
import com.whut.training.service.PlatformStatisticsProvider.Statistics;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminUserDirectoryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PlatformBindingRepository bindings;
    @Autowired PlatformStatisticsSnapshotRepository snapshots;
    @Autowired AuthTokenSessionRepository sessions;

    @Test void directoryIncludesVerifiedBindingsAndSchoolFieldsWithoutCredentials() throws Exception {
        var admin = users.save(new User(null, "directory-admin", null, "test", UserRole.ADMIN));
        var member = new User(null, "directory-member", null, "test", UserRole.USER);
        member.setRealName("成员姓名");
        member.setCollege("成员学院");
        member.setClassName("成员班级");
        member.setCodeforcesHandle("CfDirectory");
        member.setAtcoderHandle("AcDirectory");
        String avatar = "data:image/png;base64,aW1hZ2U=";
        member.setAvatarUrl(avatar);
        users.save(member);
        long now = Instant.now().getEpochSecond();
        bindings.ensure(member.getId(), "nowcoder");
        bindings.finish(member.getId(), "nowcoder", "916013", now);
        bindings.ensure(member.getId(), "luogu");
        bindings.start(member.getId(), "luogu", "916014", "pending-fixture", now);
        String memberToken = token(member, now);
        String adminToken = token(admin, now);
        mvc.perform(get("/api/admin/users").header("Authorization", memberToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/users").header("Authorization", adminToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].realName", hasItems("成员姓名")))
                .andExpect(jsonPath("$.data[*].college", hasItems("成员学院")))
                .andExpect(jsonPath("$.data[*].className", hasItems("成员班级")))
                .andExpect(jsonPath("$.data[*].bindings.codeforces", hasItems("CfDirectory")))
                .andExpect(jsonPath("$.data[*].bindings.atcoder", hasItems("AcDirectory")))
                .andExpect(jsonPath("$.data[*].bindings.nowcoder", hasItems("916013")))
                .andExpect(jsonPath("$.data[*].bindings.luogu", not(hasItems("916014"))))
                .andExpect(jsonPath("$.data[*].hasAvatar", hasItems(true)))
                .andExpect(jsonPath("$.data[*].avatarUrl").isEmpty())
                .andExpect(content().string(not(org.hamcrest.Matchers.containsString("pending-fixture"))))
                .andExpect(jsonPath("$.data[*].password").isEmpty());

        String avatars = "/api/admin/users/avatars";
        String ids = member.getId() + "," + admin.getId();
        mvc.perform(get(avatars).param("ids", ids).header("Authorization", memberToken))
                .andExpect(status().isForbidden());
        mvc.perform(get(avatars).param("ids", ids).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data['" + member.getId() + "']").value(avatar))
                .andExpect(jsonPath("$.data['" + admin.getId() + "']").doesNotExist());
        mvc.perform(get(avatars).param("ids", "1,".repeat(20) + "1").header("Authorization", adminToken))
                .andExpect(status().isBadRequest());
    }

    @Test void directoryNamesMatchOnlyTheCurrentlyVerifiedPlatformAndUid() throws Exception {
        var admin = users.save(new User(null, "names-admin", null, "test", UserRole.ADMIN));
        var member = users.save(new User(null, "names-member", null, "test", UserRole.USER));
        long now = Instant.now().getEpochSecond();
        String auth = token(admin, now);
        Long id = member.getId();
        bindings.ensure(id, "nowcoder");
        bindings.ensure(id, "luogu");
        bindings.finish(id, "nowcoder", "916015", now);
        bindings.start(id, "luogu", "916015", "pending", now);
        snapshots.save(id, "nowcoder", "916015", new Statistics(null, null, null, Instant.now(), false, false, "牛客昵称"));
        snapshots.save(id, "luogu", "916015", new Statistics(null, null, null, Instant.now(), false, false, "洛谷昵称"));
        mvc.perform(get("/api/admin/users").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].bindings.nowcoder", hasItems("916015")))
                .andExpect(jsonPath("$.data[*].bindingNames.nowcoder", hasItems("牛客昵称")))
                .andExpect(jsonPath("$.data[*].bindingNames.luogu", not(hasItems("洛谷昵称"))));
        bindings.finish(id, "luogu", "916015", now);
        bindings.finish(id, "nowcoder", "916016", now);
        mvc.perform(get("/api/admin/users").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].bindings.nowcoder", hasItems("916016")))
                .andExpect(jsonPath("$.data[*].bindingNames.nowcoder", not(hasItems("牛客昵称"))))
                .andExpect(jsonPath("$.data[*].bindingNames.luogu", hasItems("洛谷昵称")));
    }

    @Test void schoolProfileEditIsRestrictedToAdministratorsAndSchoolFields() throws Exception {
        var admin = users.save(new User(null, "school-admin", null, "test", UserRole.ADMIN));
        var root = users.save(new User(null, "school-root", null, "test", UserRole.SUPER_ADMIN));
        var member = users.save(new User(null, "school-member", null, "test", UserRole.USER));
        long now = Instant.now().getEpochSecond();
        String url = "/api/admin/users/" + member.getId() + "/school-profile";
        String adminToken = token(admin, now);
        String payload = """
                {"realName":"  陈一  ","college":"计算机学院","className":"计算机2301",
                 "role":"ADMIN","username":"other","password":"modified"}
                """;
        mvc.perform(patch(url).header("Authorization", token(member, now))
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isForbidden());
        mvc.perform(patch(url).header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.realName").value("陈一"))
                .andExpect(jsonPath("$.data.college").value("计算机学院"))
                .andExpect(jsonPath("$.data.className").value("计算机2301"))
                .andExpect(jsonPath("$.data.password").doesNotExist());
        mvc.perform(patch(url).header("Authorization", adminToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"realName\":\"" + "陈".repeat(101) + "\"}")).andExpect(status().isBadRequest());
        mvc.perform(patch(url).header("Authorization", adminToken).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
        mvc.perform(patch(url).header("Authorization", token(root, now)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"college\":\"  \",\"className\":\"计算机2302\"}")).andExpect(status().isOk());
        User saved = users.findById(member.getId()).orElseThrow();
        assertThat(saved.getRealName()).isEqualTo("陈一");
        assertThat(saved.getCollege()).isNull();
        assertThat(saved.getClassName()).isEqualTo("计算机2302");
        assertThat(saved.getRole()).isEqualTo(UserRole.USER);
        assertThat(saved.getUsername()).isEqualTo("school-member");
        assertThat(saved.getPassword()).isEqualTo("test");
    }

    private String token(User user, long now) {
        String token = "directory-token-" + user.getId();
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(
                user.getId(), token, token + "-refresh", now + 3600, now + 3600, now));
        return "Bearer " + token;
    }
}
