package edu.zju.approval.auth;

import java.io.Serializable;
import java.util.Set;

public record AuthenticatedUser(
        long userId,
        String username,
        String fullName,
        Long departmentId,
        Set<String> roleKeys,
        String accountStatus,
        long authorizationVersion) implements Serializable {

    public AuthenticatedUser {
        roleKeys = Set.copyOf(roleKeys);
    }

    public AuthenticatedUser(long userId, String username, String fullName, Long departmentId,
                             Set<String> roleKeys, String accountStatus) {
        this(userId, username, fullName, departmentId, roleKeys, accountStatus, 0L);
    }
}
