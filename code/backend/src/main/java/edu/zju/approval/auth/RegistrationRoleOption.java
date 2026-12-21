package edu.zju.approval.auth;

import java.util.List;

public record RegistrationRoleOption(
        String roleKey,
        String displayName,
        String description,
        List<String> permissions,
        boolean elevated) {
}
