package edu.zju.approval.workflow.snapshot;

import edu.zju.approval.workflow.definition.WorkflowNodeDefinition;
import edu.zju.approval.workflow.definition.WorkflowVersionReference;

import java.util.Objects;

public record WorkflowNodeRuleSnapshot(String definitionHash, String nodeDefinitionHash,
                                       WorkflowVersionReference source,
                                       WorkflowNodeDefinition node,
                                       boolean conditionResult) {
    public WorkflowNodeRuleSnapshot {
        requireHash(definitionHash, "definitionHash");
        requireHash(nodeDefinitionHash, "nodeDefinitionHash");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(node, "node");
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("sha256:[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a sha256 hash");
        }
    }
}
