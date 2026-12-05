package edu.zju.approval.workflow.write;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.workflow.approver.ApproverResolutionResult;
import edu.zju.approval.workflow.definition.DefaultFixedWorkflowRegistry;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowCreationCommandTests {
    private final WorkflowSnapshotCodec codec =
            new WorkflowSnapshotCodec(new ObjectMapper().findAndRegisterModules());

    @Test
    void commandsOnlyExposeReadyCodecOutputAndPreserveGeneratedIdSlots() {
        var definition = new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.PROCUREMENT);
        var frozen = codec.freezeDefinition(definition, Instant.parse("2026-12-04T08:30:15.123Z"));
        var instance = CreateWorkflowInstanceCommand.ready(10, null,
                DefaultFixedWorkflowRegistry.PROCUREMENT_V1, frozen, WorkflowInstanceStatus.PENDING, codec);
        instance.setId(20L);
        assertThat(instance.getId()).isEqualTo(20L);
        assertThat(instance.getDefinitionSnapshotState()).isEqualTo(SnapshotPersistenceState.READY);
        assertThat(codec.writeDefinition(codec.readDefinition(instance.getDefinitionSnapshot())))
                .isEqualTo(instance.getDefinitionSnapshot());

        var rule = codec.freezeRule(frozen, definition.nodes().getFirst(), true);
        var node = CreateWorkflowNodeCommand.ready(instance.getId(), rule, WorkflowNodeStatus.WAITING, codec);
        node.setId(30L);
        assertThat(node.getId()).isEqualTo(30L);
        assertThat(node.getRuleSnapshotState()).isEqualTo(SnapshotPersistenceState.READY);
        assertThat(codec.readRule(node.getRuleSnapshot()).nodeDefinitionHash())
                .isEqualTo(rule.nodeDefinitionHash());

        var assignee = new CreateAssigneeSnapshotCommand(node.getId(),
                new ApproverResolutionResult.ResolvedApprover(40,
                        ApproverResolutionResult.SourceType.POSITION_ASSIGNMENT, 50L, 1));
        assertThat(assignee.getResolutionType())
                .isEqualTo(ApproverResolutionResult.SourceType.POSITION_ASSIGNMENT);
        assertThat(assignee.getSourceAssignmentId()).isEqualTo(50L);
    }

    @Test
    void rejectsSnapshotSourceMismatchAndInvalidNodeState() {
        var definition = new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.PROCUREMENT);
        var frozen = codec.freezeDefinition(definition, Instant.parse("2026-12-04T08:30:15.123Z"));
        assertThatThrownBy(() -> CreateWorkflowInstanceCommand.ready(10, 99L, null,
                frozen, WorkflowInstanceStatus.PENDING, codec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");

        var skipped = codec.freezeRule(frozen, definition.nodes().getFirst(), false);
        assertThatThrownBy(() -> CreateWorkflowNodeCommand.ready(20, skipped,
                WorkflowNodeStatus.WAITING, codec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("false condition");
    }
}
