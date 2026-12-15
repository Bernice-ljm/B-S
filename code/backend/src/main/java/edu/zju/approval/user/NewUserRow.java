package edu.zju.approval.user;

public final class NewUserRow {

    private Long id;
    private final String username;
    private final String fullName;
    private final String email;
    private final String passwordHash;
    private final String status;

    public NewUserRow(String username, String fullName, String email,
                      String passwordHash, String status) {
        this.username = username;
        this.fullName = fullName;
        this.email = email;
        this.passwordHash = passwordHash;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getStatus() {
        return status;
    }
}
