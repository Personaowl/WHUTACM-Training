package com.whut.training.service;

import com.whut.training.domain.dto.*;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Transactional
class ProblemListAccessIntegrationTest {
    @Autowired ProblemListService service;
    @Autowired com.whut.training.repository.ProblemListRepository repository;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired UserRepository users;
    private User user(String name, UserRole role) { return users.save(new User(null,name,null,"password",role)); }
    private ProblemListItemRequest item(String name) { return new ProblemListItemRequest(name,"https://example.com/"+name,null,null,null,null); }
    private void forbidden(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.getCode()).isEqualTo(403));
    }
    @Test void publishedListsAreReadOnlyForEveryoneExceptTheirCreator() {
        var admin=user("list-publisher",UserRole.ADMIN);
        var reader=user("list-reader",UserRole.USER);
        var otherAdmin=user("list-other-admin",UserRole.SUPER_ADMIN);
        var list=service.create(admin,new ProblemListSaveRequest("专题",null,true)).list();
        var problem=service.addItem(admin,list.id(),item("original"));
        assertThat(service.get(reader,list.id()).list().archived()).isFalse();
        for(var viewer:java.util.List.of(reader,otherAdmin)) {
            forbidden(() -> service.addItem(viewer,list.id(),item("added")));
            forbidden(() -> service.updateItem(viewer,list.id(),problem.id(),item("changed")));
            forbidden(() -> service.deleteItem(viewer,list.id(),problem.id()));
            forbidden(() -> service.delete(viewer,list.id()));
        }
        assertThat(list.official()).isTrue();
        var regular = service.create(reader, new ProblemListSaveRequest("成员题单", null, true)).list();
        assertThat(regular.official()).isFalse();
        assertThat(service.listVisible(reader)).extracting(ProblemListSummary::id)
                .containsSubsequence(list.id(), regular.id());
        service.updateItem(admin,list.id(),problem.id(),item("owner-change"));
        assertThat(service.get(reader,list.id()).problems().get(0).title()).isEqualTo("owner-change");
    }
    @Test void communityIsReadOnlyAndNotAttributedToItsLegacyPlaceholderOwner() {
        var a = user("community-a", UserRole.USER);
        var b = user("community-b", UserRole.ADMIN);
        var id = repository.createList(a.getId(), "公共题单", null, true);
        jdbc.update("UPDATE problem_list SET community_key='community' WHERE id=?", id);
        assertThat(service.listVisible(a)).noneMatch(ProblemListSummary::archived);
        var itemId = repository.addItem(id, "old", "https://example.com/old", null, null, null, null, b.getId());
        var detail = service.get(a, id);
        assertThat(detail.list().archived()).isTrue();
        assertThat(detail.list().ownerUserId()).isNull();
        assertThat(detail.problems()).hasSize(1);
        forbidden(() -> service.addItem(a, id, item("oops")));
        forbidden(() -> service.deleteItem(b, id, itemId));
        forbidden(() -> service.delete(a, id));
        forbidden(() -> service.update(a, id, new ProblemListSaveRequest("rename", null, false)));
    }
    @Test void privateListsRemainPrivate() {
        var owner=user("private-owner",UserRole.USER); var viewer=user("private-admin",UserRole.ADMIN);
        var list=service.create(owner,new ProblemListSaveRequest("私人",null,false)).list();
        forbidden(() -> service.get(viewer,list.id()));
        forbidden(() -> service.addItem(viewer,list.id(),item("not-allowed")));
    }
}
