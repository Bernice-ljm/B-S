package edu.zju.approval.workflow.write;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.workflow.runtime.IdempotencyStatus;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface WorkflowWriteMapper {
    Optional<WorkflowTaskRelation> findTaskRelation(@Param("taskId") long taskId);
    Optional<LockedApplication> lockApplication(@Param("applicationId") long applicationId);
    Optional<LockedWorkflowInstance> lockWorkflowInstanceByApplicationId(@Param("applicationId") long applicationId);
    List<LockedWorkflowNode> lockNodesByInstanceId(@Param("instanceId") long instanceId);
    List<LockedWorkflowAssigneeSnapshot> lockAssigneeSnapshotsByNodeId(@Param("nodeId") long nodeId);
    List<LockedWorkflowTask> lockTasksByNodeId(@Param("nodeId") long nodeId);
    Optional<LockedIdempotencyRecord> lockIdempotencyRecord(@Param("actorId") long actorId,
            @Param("operation") String operation, @Param("idempotencyKey") String idempotencyKey);
    int insertWorkflowInstance(CreateWorkflowInstanceCommand command);
    int insertWorkflowNode(CreateWorkflowNodeCommand command);
    int insertAssigneeSnapshot(CreateAssigneeSnapshotCommand command);
    int insertApprovalLog(CreateApprovalLogCommand command);
    int insertDelegatedApprovalAudit(@Param("idempotencyRecordId") long idempotencyRecordId,
                                     @Param("delegationId") long delegationId,
                                     @Param("responsibleAssigneeId") long responsibleAssigneeId,
                                     @Param("actualActorId") long actualActorId);
    int updateApplicationStatus(@Param("id") long id, @Param("expectedStatus") ApplicationStatus expectedStatus,
            @Param("expectedRowVersion") int expectedRowVersion, @Param("targetStatus") ApplicationStatus targetStatus,
            @Param("submittedAt") LocalDateTime submittedAt, @Param("occurredAt") LocalDateTime occurredAt);
    int updateWorkflowInstance(@Param("id") long id, @Param("expectedStatus") WorkflowInstanceStatus expectedStatus,
            @Param("expectedRowVersion") int expectedRowVersion, @Param("targetStatus") WorkflowInstanceStatus targetStatus,
            @Param("currentNodeId") Long currentNodeId, @Param("completedAt") LocalDateTime completedAt,
            @Param("occurredAt") LocalDateTime occurredAt);
    int updateNodeStatus(@Param("id") long id, @Param("instanceId") long instanceId,
            @Param("expectedStatus") WorkflowNodeStatus expectedStatus,
            @Param("targetStatus") WorkflowNodeStatus targetStatus, @Param("actedAt") LocalDateTime actedAt);
    int updateTaskStatus(@Param("id") long id, @Param("nodeId") long nodeId,
            @Param("actorId") long actorId, @Param("expectedStatus") WorkflowTaskStatus expectedStatus,
            @Param("targetStatus") WorkflowTaskStatus targetStatus, @Param("opinion") String opinion,
            @Param("actedAt") LocalDateTime actedAt);
    int cancelTask(@Param("id") long id, @Param("nodeId") long nodeId,
                   @Param("actedAt") LocalDateTime actedAt);
    int insertTask(CreateWorkflowTaskCommand command);
    int insertIdempotencyRecord(CreateIdempotencyRecordCommand command);
    int completeIdempotencyRecord(@Param("id") long id, @Param("savedResult") String savedResult,
            @Param("completedAt") LocalDateTime completedAt);
    long countPendingTasks(@Param("assigneeId") long assigneeId,
            @Param("applicationType") edu.zju.approval.application.domain.ApplicationType applicationType,
            @Param("applicantKeyword") String applicantKeyword,
            @Param("keyword") String keyword,
            @Param("createdFrom") LocalDateTime createdFrom,
            @Param("createdTo") LocalDateTime createdTo);
    List<PendingWorkflowTask> findPendingTasks(@Param("assigneeId") long assigneeId,
            @Param("applicationType") edu.zju.approval.application.domain.ApplicationType applicationType,
            @Param("applicantKeyword") String applicantKeyword,
            @Param("keyword") String keyword,
            @Param("createdFrom") LocalDateTime createdFrom,
            @Param("createdTo") LocalDateTime createdTo,
            @Param("limit") int limit, @Param("offset") long offset);
    long countHandledTasks(@Param("actorId") long actorId,
            @Param("applicationType") edu.zju.approval.application.domain.ApplicationType applicationType,
            @Param("result") WorkflowTaskStatus result,
            @Param("keyword") String keyword,
            @Param("actedFrom") LocalDateTime actedFrom,
            @Param("actedTo") LocalDateTime actedTo);
    List<HandledWorkflowTask> findHandledTasks(@Param("actorId") long actorId,
            @Param("applicationType") edu.zju.approval.application.domain.ApplicationType applicationType,
            @Param("result") WorkflowTaskStatus result,
            @Param("keyword") String keyword,
            @Param("actedFrom") LocalDateTime actedFrom,
            @Param("actedTo") LocalDateTime actedTo,
            @Param("limit") int limit, @Param("offset") long offset);
}
