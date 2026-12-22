package edu.zju.approval.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAnySetter;

@JsonIgnoreProperties(ignoreUnknown = false)
public final class UpdateProfileRequest {
    private String fullName;
    private String email;
    private boolean fullNamePresent;
    private boolean emailPresent;

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public boolean isFullNamePresent() {
        return fullNamePresent;
    }

    public boolean isEmailPresent() {
        return emailPresent;
    }

    @JsonProperty("fullName")
    public void setFullName(String fullName) {
        this.fullName = fullName;
        this.fullNamePresent = true;
    }
    @JsonProperty("email")
    public void setEmail(String email) {
        this.email = email;
        this.emailPresent = true;
    }

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unknown field");
    }
}
