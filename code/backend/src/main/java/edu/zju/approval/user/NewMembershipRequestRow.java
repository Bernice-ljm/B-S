package edu.zju.approval.user;

public final class NewMembershipRequestRow {

    private Long id;
    private final long userId;
    private final long requestedDepartmentId;

    public NewMembershipRequestRow(long userId, long requestedDepartmentId) {
        this.userId = userId;
        this.requestedDepartmentId = requestedDepartmentId;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public long getUserId() {
        return userId;
    }

    public long getRequestedDepartmentId() {
        return requestedDepartmentId;
    }
}
