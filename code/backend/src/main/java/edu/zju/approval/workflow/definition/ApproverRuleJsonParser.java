package edu.zju.approval.workflow.definition;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Set;
import java.util.ArrayList;

public class ApproverRuleJsonParser {
    private static final Set<String> DUTY_FIELDS = Set.of("schemaVersion", "type");
    private static final Set<String> DIRECT_FIELDS = Set.of("schemaVersion", "type", "userId");
    private static final Set<String> DIRECT_USERS_FIELDS = Set.of("schemaVersion", "type", "userIds");
    private final ObjectMapper objectMapper;

    @SuppressWarnings("deprecation")
    public ApproverRuleJsonParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }

    public ApproverRuleDefinition parse(String rawJson, String dutyKey) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            if (root == null || !root.isObject()) {
                fail("assignee rule root must be an object");
            }
            JsonNode schema = root.get("schemaVersion");
            JsonNode typeNode = root.get("type");
            if (schema == null || !schema.isIntegralNumber() || !schema.canConvertToInt() || schema.intValue() != 1) {
                fail("schemaVersion must be integer 1");
            }
            if (typeNode == null || !typeNode.isTextual()) {
                fail("type must be present as a string");
            }
            String type = typeNode.textValue();
            return switch (type) {
                case "APPLICANT_DEPARTMENT_DUTY" -> {
                    exactFields(root, DUTY_FIELDS);
                    if (dutyKey == null || dutyKey.isBlank() || DirectUserRule.RESERVED_DUTY_KEY.equals(dutyKey)) {
                        fail("applicant-department rule requires a real duty_key");
                    }
                    yield new ApplicantDepartmentDutyRule(dutyKey);
                }
                case "DIRECT_USER" -> {
                    exactFields(root, DIRECT_FIELDS);
                    JsonNode userId = root.get("userId");
                    if (userId == null || !userId.isIntegralNumber() || !userId.canConvertToLong()
                            || userId.longValue() <= 0) {
                        fail("DIRECT_USER userId must be a positive integer");
                    }
                    if (!DirectUserRule.RESERVED_DUTY_KEY.equals(dutyKey)) {
                        fail("DIRECT_USER requires reserved duty_key DIRECT_USER");
                    }
                    yield new DirectUserRule(userId.longValue());
                }
                case "DIRECT_USERS" -> {
                    exactFields(root, DIRECT_USERS_FIELDS);
                    JsonNode userIds = root.get("userIds");
                    if (userIds == null || !userIds.isArray()) {
                        fail("DIRECT_USERS userIds must be an array");
                    }
                    var ids = new ArrayList<Long>();
                    for (JsonNode userId : userIds) {
                        if (!userId.isIntegralNumber() || !userId.canConvertToLong() || userId.longValue() <= 0) {
                            fail("DIRECT_USERS userIds must contain positive integers");
                        }
                        ids.add(userId.longValue());
                    }
                    if (!DirectUsersRule.RESERVED_DUTY_KEY.equals(dutyKey)) {
                        fail("DIRECT_USERS requires reserved duty_key DIRECT_USERS");
                    }
                    try {
                        yield new DirectUsersRule(ids);
                    } catch (IllegalArgumentException exception) {
                        throw failure(exception.getMessage(), exception);
                    }
                }
                default -> throw failure("unknown assignee rule type: " + type, null);
            };
        } catch (WorkflowDefinitionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw failure("invalid assignee rule JSON", ex);
        }
    }

    private static void exactFields(JsonNode root, Set<String> allowed) {
        root.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) {
                fail("unknown assignee rule field: " + name);
            }
        });
        if (root.size() != allowed.size()) {
            fail("assignee rule has missing fields");
        }
    }

    private static void fail(String message) {
        throw failure(message, null);
    }

    private static WorkflowDefinitionException failure(String message, Throwable cause) {
        return new WorkflowDefinitionException(WorkflowDefinitionException.Reason.INVALID_APPROVER_RULE,
                message, cause);
    }
}
