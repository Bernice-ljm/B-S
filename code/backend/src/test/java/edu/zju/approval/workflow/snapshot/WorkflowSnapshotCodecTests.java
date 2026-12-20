package edu.zju.approval.workflow.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.AlwaysCondition;
import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.DefaultFixedWorkflowRegistry;
import edu.zju.approval.workflow.definition.DirectUserRule;
import edu.zju.approval.workflow.definition.DirectUsersRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import edu.zju.approval.workflow.definition.JsonConditionRuleSource;
import edu.zju.approval.workflow.definition.TemplateWorkflowNodeReference;
import edu.zju.approval.workflow.definition.TemplateWorkflowVersionReference;
import edu.zju.approval.workflow.definition.WorkflowNodeDefinition;
import edu.zju.approval.workflow.definition.WorkflowPlanDefinition;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static edu.zju.approval.workflow.snapshot.SnapshotCodecException.Reason;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowSnapshotCodecTests {
    @Test
    void roundTripsOrderedMultiApproverRule() {
        var definition = new WorkflowPlanDefinition(new TemplateWorkflowVersionReference(10, 20, 3),
                ApplicationType.CUSTOM, List.of(node(31, 1, "会签", ApprovalMode.ALL,
                new DirectUsersRule(List.of(41L, 42L)), AlwaysCondition.INSTANCE)), Map.of());
        var snapshot = codec.freezeDefinition(definition, Instant.parse("2026-07-01T00:00:00Z"));
        assertThat(codec.readDefinition(codec.writeDefinition(snapshot)).definition().nodes().getFirst().approverRule())
                .isEqualTo(new DirectUsersRule(List.of(41L, 42L)));
    }
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-12-04T08:30:15.123Z");

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final WorkflowSnapshotCodec codec = new WorkflowSnapshotCodec(objectMapper);

    @Test
    void fixedDefinitionRoundTripsWithStableCanonicalJsonAndEveryCurrentDutyRule() throws Exception {
        var definition = new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.PROCUREMENT);
        var snapshot = codec.freezeDefinition(definition, EFFECTIVE_AT);

        String first = codec.writeDefinition(snapshot);
        var restored = codec.readDefinition(first);
        String second = codec.writeDefinition(restored);

        assertThat(second).isEqualTo(first);
        assertThat(restored.definition().versionReference()).isEqualTo(snapshot.definition().versionReference());
        assertThat(restored.definition().businessType()).isEqualTo(snapshot.definition().businessType());
        assertThat(restored.definition().nodes()).usingRecursiveComparison()
                .ignoringFieldsMatchingRegexes(".*conditionRule.rawJson")
                .isEqualTo(snapshot.definition().nodes());
        assertThat(codec.definitionHash(restored)).matches("sha256:[0-9a-f]{64}");
        assertThat(restored.definition().nodes()).extracting(WorkflowNodeDefinition::approverRule)
                .containsExactly(new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"),
                        new FixedDepartmentDutyRule("FINANCE", "FINANCE_APPROVER"));
        assertThat(objectMapper.readTree(first).path("source").path("type").asText()).isEqualTo("FIXED");
    }

    @Test
    void templateDefinitionRoundTripsAllModesDirectUserAndCompositeConditionAst() throws Exception {
        var definition = customDefinition();
        var snapshot = codec.freezeDefinition(definition, EFFECTIVE_AT);

        String first = codec.writeDefinition(snapshot);
        var restored = codec.readDefinition(first);
        String second = codec.writeDefinition(restored);

        assertThat(second).isEqualTo(first);
        assertThat(restored.definition().versionReference()).isEqualTo(snapshot.definition().versionReference());
        assertThat(restored.definition().businessType()).isEqualTo(snapshot.definition().businessType());
        assertThat(restored.definition().nodes()).usingRecursiveComparison()
                .ignoringFieldsMatchingRegexes(".*conditionRule.rawJson")
                .isEqualTo(snapshot.definition().nodes());
        assertThat(restored.definition().nodes()).extracting(WorkflowNodeDefinition::approvalMode)
                .containsExactly(ApprovalMode.SINGLE, ApprovalMode.ALL, ApprovalMode.ANY_ONE);
        assertThat(restored.definition().nodes().getFirst().approverRule())
                .isEqualTo(new DirectUserRule(42));
        assertThat(restored.definition().conditionFields().keySet())
                .containsExactlyInAnyOrder("amount", "submittedAt", "urgent");
        var json = objectMapper.readTree(first);
        assertThat(json.path("source").path("type").asText()).isEqualTo("TEMPLATE");
        assertThat(json.path("nodes").get(1).path("condition").path("root").path("type").asText())
                .isEqualTo("ALL_OF");
    }

    @Test
    void ruleSnapshotRoundTripsIndependentlyAndKeepsDefinitionAndNodeHashes() {
        var definition = codec.freezeDefinition(customDefinition(), EFFECTIVE_AT);
        var rule = codec.freezeRule(definition, definition.definition().nodes().get(1), true);

        String first = codec.writeRule(rule);
        var restored = codec.readRule(first);
        String second = codec.writeRule(restored);

        assertThat(second).isEqualTo(first);
        assertThat(restored.source()).isEqualTo(rule.source());
        assertThat(restored.node()).usingRecursiveComparison()
                .ignoringFieldsMatchingRegexes("conditionRule.rawJson")
                .isEqualTo(rule.node());
        assertThat(restored.definitionHash()).isEqualTo(codec.definitionHash(definition));
        assertThat(restored.node().conditionRule()).isInstanceOf(JsonConditionRuleSource.class);
    }

    @Test
    void snapshotDoesNotReadMutableTemplateStateAfterItIsFrozen() {
        var original = codec.freezeDefinition(customDefinition(), EFFECTIVE_AT);
        String frozen = codec.writeDefinition(original);

        var replacement = new WorkflowPlanDefinition(
                new TemplateWorkflowVersionReference(10, 20, 2), ApplicationType.CUSTOM,
                List.of(node(999, 1, "replacement", ApprovalMode.SINGLE,
                        new DirectUserRule(99), AlwaysCondition.INSTANCE)), Map.of());
        codec.freezeDefinition(replacement, EFFECTIVE_AT.plusSeconds(10));

        assertThat(codec.writeDefinition(original)).isEqualTo(frozen);
        assertThat(codec.writeDefinition(codec.readDefinition(frozen))).isEqualTo(frozen);
    }

    @Test
    void rejectsEmptyMalformedDuplicateMissingVersionAndUnsupportedVersion() {
        rejectsDefinition("", Reason.JSON_FORMAT);
        rejectsDefinition("{", Reason.JSON_FORMAT);
        rejectsDefinition("{}", Reason.STRUCTURE);
        rejectsDefinition("{\"schemaVersion\":1,\"schemaVersion\":1}", Reason.JSON_FORMAT);

        String valid = codec.writeDefinition(codec.freezeDefinition(customDefinition(), EFFECTIVE_AT));
        ObjectNode missing = (ObjectNode) read(valid);
        missing.remove("schemaVersion");
        rejectsDefinition(missing.toString(), Reason.STRUCTURE);
        ObjectNode unsupported = (ObjectNode) read(valid);
        unsupported.put("schemaVersion", 2);
        rejectsDefinition(unsupported.toString(), Reason.SCHEMA_VERSION);
    }

    @Test
    void rejectsUnknownExtraAndMissingRuleFieldsAndWrongTypes() {
        String valid = codec.writeDefinition(codec.freezeDefinition(customDefinition(), EFFECTIVE_AT));

        ObjectNode unknown = (ObjectNode) read(valid);
        ((ObjectNode) unknown.path("nodes").get(0).path("approverRule")).put("type", "UNKNOWN");
        rejectsDefinition(unknown.toString(), Reason.UNSUPPORTED_TYPE);

        ObjectNode missing = (ObjectNode) read(valid);
        ((ObjectNode) missing.path("nodes").get(0).path("approverRule")).remove("userId");
        rejectsDefinition(missing.toString(), Reason.STRUCTURE);

        ObjectNode extra = (ObjectNode) read(valid);
        ((ObjectNode) extra.path("nodes").get(0).path("approverRule")).put("fallback", true);
        rejectsDefinition(extra.toString(), Reason.STRUCTURE);

        ObjectNode wrongType = (ObjectNode) read(valid);
        ((ObjectNode) wrongType.path("nodes").get(0).path("approverRule")).put("userId", "42");
        rejectsDefinition(wrongType.toString(), Reason.STRUCTURE);
    }

    @Test
    void rejectsInvalidConditionsEmptyRulesAndSemanticMismatches() {
        String valid = codec.writeDefinition(codec.freezeDefinition(customDefinition(), EFFECTIVE_AT));

        ObjectNode unknownCondition = (ObjectNode) read(valid);
        ((ObjectNode) unknownCondition.path("nodes").get(1).path("condition").path("root"))
                .put("type", "FUTURE_CONDITION");
        rejectsDefinition(unknownCondition.toString(), Reason.SEMANTIC_VALIDATION);

        ObjectNode emptyRule = (ObjectNode) read(valid);
        ((ObjectNode) emptyRule.path("nodes").get(0)).set("approverRule", objectMapper.createObjectNode());
        rejectsDefinition(emptyRule.toString(), Reason.STRUCTURE);

        ObjectNode sourceMismatch = (ObjectNode) read(valid);
        ((ObjectNode) sourceMismatch.path("nodes").get(0).path("nodeReference"))
                .put("type", "FIXED_NODE").put("nodeKey", "N1").remove("templateNodeId");
        rejectsDefinition(sourceMismatch.toString(), Reason.SEMANTIC_VALIDATION);
    }

    @Test
    void rejectsRuleHashTamperingUnknownFieldsAndUnsupportedConditionTypes() {
        var definition = codec.freezeDefinition(customDefinition(), EFFECTIVE_AT);
        String valid = codec.writeRule(codec.freezeRule(definition, definition.definition().nodes().get(1), true));

        ObjectNode tampered = (ObjectNode) read(valid);
        tampered.put("nodeName", "changed after hashing");
        rejectsRule(tampered.toString(), Reason.HASH_MISMATCH);

        ObjectNode extra = (ObjectNode) read(valid);
        extra.put("unexpected", 1);
        rejectsRule(extra.toString(), Reason.STRUCTURE);

        ObjectNode unsupported = (ObjectNode) read(valid);
        ((ObjectNode) unsupported.path("condition").path("root")).put("type", "FUTURE");
        rejectsRule(unsupported.toString(), Reason.UNSUPPORTED_TYPE);
    }

    @Test
    void rejectsRuleNodeThatDoesNotBelongToDefinitionAndNonCanonicalInstant() {
        var definition = codec.freezeDefinition(customDefinition(), EFFECTIVE_AT);
        var foreign = node(999, 1, "foreign", ApprovalMode.SINGLE,
                new DirectUserRule(1), AlwaysCondition.INSTANCE);
        assertThatThrownBy(() -> codec.freezeRule(definition, foreign, true))
                .isInstanceOf(SnapshotCodecException.class)
                .extracting(ex -> ((SnapshotCodecException) ex).reason())
                .isEqualTo(Reason.SEMANTIC_VALIDATION);

        ObjectNode nonCanonical = (ObjectNode) read(codec.writeDefinition(definition));
        nonCanonical.put("effectiveAt", "2026-12-04T16:30:15.123+08:00");
        rejectsDefinition(nonCanonical.toString(), Reason.STRUCTURE);
    }

    private WorkflowPlanDefinition customDefinition() {
        var fields = new LinkedHashMap<String, ConditionFieldDefinition>();
        fields.put("urgent", new ConditionFieldDefinition("urgent", TemplateFieldType.BOOLEAN, true));
        fields.put("amount", new ConditionFieldDefinition("amount", TemplateFieldType.DECIMAL, true));
        fields.put("submittedAt", new ConditionFieldDefinition("submittedAt", TemplateFieldType.DATETIME, true));
        return new WorkflowPlanDefinition(new TemplateWorkflowVersionReference(10, 20, 3),
                ApplicationType.CUSTOM,
                List.of(
                        node(31, 1, "指定用户", ApprovalMode.SINGLE, new DirectUserRule(42),
                                AlwaysCondition.INSTANCE),
                        node(32, 2, "部门会签", ApprovalMode.ALL,
                                new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"),
                                condition("""
                                        {"type":"ALL_OF","conditions":[
                                          {"type":"COMPARISON","field":"amount","operator":"GTE","value":10000.00},
                                          {"type":"COMPARISON","field":"urgent","operator":"EQ","value":true}
                                        ]}
                                        """)),
                        node(33, 3, "部门或签", ApprovalMode.ANY_ONE,
                                new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"),
                                condition("""
                                        {"type":"ANY_OF","conditions":[
                                          {"type":"COMPARISON","field":"submittedAt","operator":"GT",
                                           "value":"2026-12-01T00:00:00"},
                                          {"type":"ALWAYS"}
                                        ]}
                                        """))), fields);
    }

    private static WorkflowNodeDefinition node(long id, int sequence, String name, ApprovalMode mode,
                                               edu.zju.approval.workflow.definition.ApproverRuleDefinition rule,
                                               edu.zju.approval.workflow.definition.ConditionRuleSource condition) {
        return new WorkflowNodeDefinition(new TemplateWorkflowNodeReference(id), sequence, name, mode,
                rule, condition);
    }

    private static JsonConditionRuleSource condition(String root) {
        return new JsonConditionRuleSource("{\"schemaVersion\":1,\"root\":" + root + "}");
    }

    private com.fasterxml.jackson.databind.JsonNode read(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private void rejectsDefinition(String json, Reason reason) {
        assertThatThrownBy(() -> codec.readDefinition(json))
                .isInstanceOf(SnapshotCodecException.class)
                .extracting(ex -> ((SnapshotCodecException) ex).reason())
                .isEqualTo(reason);
    }

    private void rejectsRule(String json, Reason reason) {
        assertThatThrownBy(() -> codec.readRule(json))
                .isInstanceOf(SnapshotCodecException.class)
                .extracting(ex -> ((SnapshotCodecException) ex).reason())
                .isEqualTo(reason);
    }
}
