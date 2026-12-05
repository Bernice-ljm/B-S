package edu.zju.approval.workflow.approver;

/**
 * Resolves a validated rule after an explicit product policy has selected eligible approvers.
 * This stage defines the contract only; no default selection policy is supplied.
 */
public interface ApproverResolver {
    ApproverResolutionResult resolve(ApproverResolutionRequest request);
}
