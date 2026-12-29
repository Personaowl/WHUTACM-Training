package com.whut.training.service;

import com.whut.training.domain.dto.*;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import com.whut.training.repository.AuthTokenSessionRepository;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SharedProblemListIntegrationTest {
    @Autowired ProblemListService service;
    @Autowired UserRepository users;
    @Autowired MockMvc mvc;
    @Autowired AuthTokenSessionRepository sessions;

    private User user(String name, UserRole role) {
        return users.save(new User(null, name, null, "test-password", role));
    }
    private ProblemListItemRequest problem(String suffix) {
        return new ProblemListItemRequest("题目" + suffix, "https://example.com/" + suffix, null, null, 1200, null);
    }
    private void forbidden(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(403));
    }
    private void approve(User admin, Long id) {
        var version = service.preview(admin, id).list().reviewVersion();
        service.review(admin, id, new ProblemListReviewRequest(true, null, version));
    }

    @Test void approvalIsBoundToThePreviewAndAllContentChangesRequireReview() {
        var admin = user("review-admin", UserRole.ADMIN);
        var owner = user("review-owner", UserRole.USER);
        var reader = user("review-reader", UserRole.USER);
        var request = new ProblemListSaveRequest("DP", null, true);
        var list = service.create(owner, request).list();
        var id = list.id();
        assertThat(list.shared()).isFalse();
        assertThat(service.pending(admin)).noneMatch(row -> row.id().equals(id));
        var a = service.addItem(owner, id, problem("a"));
        forbidden(() -> service.pending(reader));
        forbidden(() -> service.preview(owner, id));
        forbidden(() -> service.get(reader, id));
        assertThat(service.pending(admin)).extracting(ProblemListSummary::id).contains(id);
        var version = service.preview(admin, id).list().reviewVersion();
        var approve = new ProblemListReviewRequest(true, null, version);
        forbidden(() -> service.review(reader, id, approve));
        service.updateItem(owner, id, a.id(), problem("edited"));
        assertThatThrownBy(() -> service.review(admin, id, approve)).isInstanceOf(BusinessException.class);
        approve(admin, id);
        assertThat(service.get(reader, id).list().shared()).isTrue();
        assertThatThrownBy(() -> service.review(admin, id, approve)).isInstanceOf(BusinessException.class);
        var b = service.addItem(owner, id, problem("b"));
        forbidden(() -> service.get(reader, id));
        approve(admin, id);
        service.deleteItem(owner, id, b.id());
        forbidden(() -> service.get(reader, id));
        approve(admin, id);
        service.updateItem(owner, id, a.id(), problem("changed"));
        forbidden(() -> service.get(reader, id));
        approve(admin, id);
        service.update(owner, id, new ProblemListSaveRequest("修改后", "新说明", true));
        forbidden(() -> service.get(reader, id));
    }

    @Test void rejectionIsPrivateAndWithdrawalInvalidatesReview() {
        var admin = user("reject-admin", UserRole.SUPER_ADMIN);
        var owner = user("reject-owner", UserRole.USER);
        var reader = user("reject-reader", UserRole.USER);
        var request = new ProblemListSaveRequest("图论", null, true);
        var id = service.create(owner, request).list().id();
        service.addItem(owner, id, problem("a"));
        long version = service.preview(admin, id).list().reviewVersion();
        assertThatThrownBy(() -> service.review(admin, id, new ProblemListReviewRequest(false, "  ", version)))
                .isInstanceOf(BusinessException.class);
        service.review(admin, id, new ProblemListReviewRequest(false, "请补充说明", version));
        assertThat(service.get(owner, id).list().reviewNote()).isEqualTo("请补充说明");
        forbidden(() -> service.get(reader, id));
        service.update(owner, id, request);
        assertThat(service.preview(admin, id).list().reviewNote()).isNull();
        service.update(owner, id, new ProblemListSaveRequest("图论", null, false));
        assertThatThrownBy(() -> service.preview(admin, id)).isInstanceOf(BusinessException.class);
        service.update(owner, id, request);
        approve(admin, id);
        assertThat(service.get(reader, id).list().reviewNote()).isNull();
    }

    @Test void ownersCanPublishAndWithdrawWithoutLeakingSavedListsOrProgress() {
        User author = user("author", UserRole.USER);
        User viewer = user("viewer", UserRole.USER);
        Long id = service.create(author, new ProblemListSaveRequest("DP", null, false)).list().id();
        var item = service.addItem(author, id, problem("one"));
        forbidden(() -> service.setFavorite(viewer, id, true));
        forbidden(() -> service.setCompleted(viewer, id, item.id(), true));
        service.update(author, id, new ProblemListSaveRequest("DP", null, true));
        approve(user("publish-admin", UserRole.ADMIN), id);
        for (int i = 0; i < 2; i++) {
            service.setFavorite(viewer, id, true);
            service.setCompleted(viewer, id, item.id(), true);
        }
        var saved = service.get(viewer, id);
        assertThat(saved.list().favorite()).isTrue();
        assertThat(saved.list().completedCount()).isOne();
        assertThat(saved.completedItemIds()).containsExactly(item.id());
        assertThat(service.get(author, id).completedItemIds()).isEmpty();
        assertThat(service.get(author, id).list().favorite()).isFalse();
        forbidden(() -> service.updateItem(viewer, id, item.id(), problem("stolen")));
        forbidden(() -> service.deleteItem(viewer, id, item.id()));
        forbidden(() -> service.addItem(viewer, id, problem("other")));
        forbidden(() -> service.update(viewer, id, new ProblemListSaveRequest("接管", null, true)));
        service.update(author, id, new ProblemListSaveRequest("DP", null, false));
        forbidden(() -> service.get(viewer, id));
        assertThat(service.listVisible(viewer)).extracting(ProblemListSummary::id).doesNotContain(id);
    }

    @Test void completionBelongsToTheSelectedListAndProblemLink() {
        User owner = user("owner", UserRole.USER);
        var id = service.create(owner, new ProblemListSaveRequest("一", null, true)).list().id();
        var other = service.create(owner, new ProblemListSaveRequest("二", null, true)).list().id();
        var item = service.addItem(owner, id, problem("a"));
        assertThatThrownBy(() -> service.setCompleted(owner, other, item.id(), true))
                .isInstanceOf(BusinessException.class);
        service.setCompleted(owner, id, item.id(), true);
        service.updateItem(owner, id, item.id(), problem("b"));
        assertThat(service.get(owner, id).completedItemIds()).isEmpty();
        service.setCompleted(owner, id, item.id(), true);
        service.setCompleted(owner, id, item.id(), false);
        assertThat(service.get(owner, id).list().completedCount()).isZero();
        approve(user("favorite-admin", UserRole.ADMIN), id);
        service.setFavorite(owner, id, true);
        service.setFavorite(owner, id, false);
        assertThat(service.get(owner, id).list().favorite()).isFalse();
        service.delete(owner, id);
    }

    @Test void authenticatedApiAcceptsMemberPublishingAndPrivateProgress() throws Exception {
        User author = user("api-list-author", UserRole.USER);
        Long id = service.create(author, new ProblemListSaveRequest("自建", null, true)).list().id();
        long now = System.currentTimeMillis() / 1000;
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(author.getId(),
                "shared-api-access", "shared-api-refresh", now + 3600, now + 7200, now));
        mvc.perform(post("/api/problem-lists/" + id + "/items")
                .header("Authorization", "Bearer shared-api-access").contentType("application/json")
                .content("{\"title\":\"API题目\",\"link\":\"https://example.com/http\",\"addedBy\":999999}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.addedBy").value(author.getId()));
        var itemId = service.get(author, id).problems().get(0).id();
        var admin = user("api-list-admin", UserRole.ADMIN);
        sessions.save(new AuthTokenSessionRepository.AuthTokenSession(admin.getId(),
                "review-access", "review-refresh", now + 3600, now + 7200, now));
        mvc.perform(get("/api/admin/problem-lists/pending").header("Authorization", "Bearer review-access"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].reviewStatus").value("PENDING"));
        mvc.perform(post("/api/admin/problem-lists/" + id + "/review")
                .header("Authorization", "Bearer review-access").contentType("application/json")
                .content("{\"approve\":true,\"version\":" + service.preview(admin, id).list().reviewVersion() + "}"))
                .andExpect(status().isOk());
        assertThat(service.get(admin, id).list().shared()).isTrue();
        mvc.perform(put("/api/problem-lists/" + id + "/items/" + itemId + "/completion?completed=true")
                .header("Authorization", "Bearer shared-api-access")).andExpect(status().isOk());
        mvc.perform(put("/api/problem-lists/" + id + "/favorite?favorite=true")
                .header("Authorization", "Bearer shared-api-access")).andExpect(status().isOk());
        mvc.perform(get("/api/problem-lists/" + id).header("Authorization", "Bearer shared-api-access"))
                .andExpect(jsonPath("$.data.list.completedCount").value(1))
                .andExpect(jsonPath("$.data.list.favorite").value(true));
        for (String path : new String[]{"/api/push", "/api/push/today"}) {
            mvc.perform(get(path).header("Authorization", "Bearer shared-api-access")).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/admin/push/pool").header("Authorization", "Bearer shared-api-access"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/push/pool").header("Authorization", "Bearer review-access"))
                .andExpect(status().isNotFound());
    }

    @Test void linksRejectScriptAndEmbeddedCredentials() {
        User owner = user("links-owner", UserRole.USER);
        Long id = service.create(owner, new ProblemListSaveRequest("安全链接", null, true)).list().id();
        for (String link : new String[]{"javascript:alert(1)", "https://user:pass@example.com/a"}) {
            assertThatThrownBy(() -> service.addItem(owner, id,
                    new ProblemListItemRequest("unsafe", link, null, null, null, null)))
                    .isInstanceOf(BusinessException.class);
        }
    }
}
