package edu.zju.approval.user;

public final class NewMembershipRequestRow {

    private Long id;
    private final long userId;
    private final long requestedDepartmentId;
    private final String requestReason;

    public NewMembershipRequestRow(long userId, long requestedDepartmentId) {
        this(userId, requestedDepartmentId, null);
    }

    public NewMembershipRequestRow(long userId, long requestedDepartmentId, String requestReason) {
        this.userId = userId;
        this.requestedDepartmentId = requestedDepartmentId;
        this.requestReason = requestReason;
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

    public String getRequestReason() {
        return requestReason;
    }
}
