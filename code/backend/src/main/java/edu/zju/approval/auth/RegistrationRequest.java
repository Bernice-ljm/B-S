package edu.zju.approval.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonAnySetter;

@JsonIgnoreProperties(ignoreUnknown = false)
public record RegistrationRequest(String username, String fullName, String email, String password,
                                  Long requestedDepartmentId, String requestedRoleKey) {
    public RegistrationRequest(String username, String fullName, String email, String password,
                               Long requestedDepartmentId) {
        this(username, fullName, email, password, requestedDepartmentId, "EMPLOYEE");
    }

    @JsonAnySetter public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unknown field");
    }
}
