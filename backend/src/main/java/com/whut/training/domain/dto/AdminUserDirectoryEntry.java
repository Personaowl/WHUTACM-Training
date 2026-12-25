package com.whut.training.domain.dto;

import com.whut.training.domain.enums.MemberType;
import com.whut.training.domain.enums.UserRole;

public record AdminUserDirectoryEntry(
        long id, String username, String displayName, String email, String realName, String college,
        String className, UserRole role, MemberType memberType, long totalPoints, Bindings bindings,
        BindingNames bindingNames, boolean hasAvatar) {
    public record Bindings(String codeforces, String atcoder, String nowcoder, String luogu) {}
    public record BindingNames(String nowcoder, String luogu) {}
}
