package com.whut.training.controller;

import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.AuthTokenSessionRepository;
import com.whut.training.repository.PlatformBindingRepository;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminUserDirectoryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PlatformBindingRepository bindings;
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

    private String token(User user, long now) {
        String token = "directory-token-" + user.getId();
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(
                user.getId(), token, token + "-refresh", now + 3600, now + 3600, now));
        return "Bearer " + token;
    }
}
