package edu.zju.approval.workflow.write;

import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.snapshot.WorkflowDefinitionSnapshot;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import edu.zju.approval.workflow.definition.FixedWorkflowVersionReference;
import edu.zju.approval.workflow.definition.TemplateWorkflowVersionReference;

import java.util.Objects;

public final class CreateWorkflowInstanceCommand {
    private Long id;
    private final long applicationId;
    private final Long templateVersionId;
    private final String fixedWorkflowVersionKey;
    private final String definitionSnapshot;
    private final String definitionSnapshotHash;
    private final SnapshotPersistenceState definitionSnapshotState;
    private final WorkflowInstanceStatus status;

    private CreateWorkflowInstanceCommand(long applicationId, Long templateVersionId,
                                          String fixedWorkflowVersionKey, String definitionSnapshot,
                                          String definitionSnapshotHash, WorkflowInstanceStatus status) {
        if (applicationId <= 0 || (templateVersionId == null) == (fixedWorkflowVersionKey == null)) {
            throw new IllegalArgumentException("workflow instance source is invalid");
        }
        if (templateVersionId != null && templateVersionId <= 0) {
            throw new IllegalArgumentException("template version id must be positive");
        }
        this.applicationId = applicationId;
        this.templateVersionId = templateVersionId;
        this.fixedWorkflowVersionKey = fixedWorkflowVersionKey;
        this.definitionSnapshot = Objects.requireNonNull(definitionSnapshot, "definitionSnapshot");
        this.definitionSnapshotHash = Objects.requireNonNull(definitionSnapshotHash, "definitionSnapshotHash");
        this.definitionSnapshotState = SnapshotPersistenceState.READY;
        this.status = Objects.requireNonNull(status, "status");
    }

    public static CreateWorkflowInstanceCommand ready(long applicationId, Long templateVersionId,
                                                       String fixedWorkflowVersionKey,
                                                       WorkflowDefinitionSnapshot snapshot,
                                                       WorkflowInstanceStatus status,
                                                       WorkflowSnapshotCodec codec) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(snapshot, "snapshot");
        switch (snapshot.definition().versionReference()) {
            case FixedWorkflowVersionReference fixed -> {
                if (templateVersionId != null || !fixed.versionKey().equals(fixedWorkflowVersionKey)) {
                    throw new IllegalArgumentException("fixed snapshot source does not match instance columns");
                }
            }
            case TemplateWorkflowVersionReference template -> {
                if (fixedWorkflowVersionKey != null
                        || !Objects.equals(templateVersionId, template.templateVersionId())) {
                    throw new IllegalArgumentException("template snapshot source does not match instance columns");
                }
            }
        }
        return new CreateWorkflowInstanceCommand(applicationId, templateVersionId, fixedWorkflowVersionKey,
                codec.writeDefinition(snapshot), codec.definitionHash(snapshot), status);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getApplicationId() { return applicationId; }
    public Long getTemplateVersionId() { return templateVersionId; }
    public String getFixedWorkflowVersionKey() { return fixedWorkflowVersionKey; }
    public String getDefinitionSnapshot() { return definitionSnapshot; }
    public String getDefinitionSnapshotHash() { return definitionSnapshotHash; }
    public SnapshotPersistenceState getDefinitionSnapshotState() { return definitionSnapshotState; }
    public WorkflowInstanceStatus getStatus() { return status; }
}
