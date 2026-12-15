package edu.zju.approval.auth;

public record MembershipRequestResponse(long id, String requestType, String status,
                                        DepartmentOption requestedDepartment) {}
