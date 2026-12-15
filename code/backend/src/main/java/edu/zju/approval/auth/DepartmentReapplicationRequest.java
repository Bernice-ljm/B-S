package edu.zju.approval.auth;

import jakarta.validation.constraints.Positive;

public record DepartmentReapplicationRequest(@Positive long requestedDepartmentId) { }
