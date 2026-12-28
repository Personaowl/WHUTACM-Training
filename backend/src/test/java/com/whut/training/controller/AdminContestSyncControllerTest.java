package com.whut.training.controller;

import com.whut.training.context.UserContext;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.service.ContestArchiveJob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminContestSyncControllerTest {
    private final ContestArchiveJob job = mock(ContestArchiveJob.class);
    private final AdminContestSyncController controller = new AdminContestSyncController(job);

    @AfterEach void cleanup() { UserContext.clear(); }

    @Test void syncAndStatusAreAdminOnly() {
        assertThatThrownBy(controller::sync).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(401));
        UserContext.setCurrentUser(new User(1L,"member",null,"test",UserRole.USER));
        assertThatThrownBy(controller::sync).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(403));
        assertThatThrownBy(controller::status).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(403));
        verifyNoInteractions(job);
        for (var role : new UserRole[]{UserRole.ADMIN,UserRole.SUPER_ADMIN}) {
            UserContext.setCurrentUser(new User(2L,"admin",null,"test",role));
            controller.sync();
            controller.status();
        }
        verify(job,times(2)).syncNow();
        verify(job,times(2)).status();
    }
}
