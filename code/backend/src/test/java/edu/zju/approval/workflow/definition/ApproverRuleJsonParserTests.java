package edu.zju.approval.workflow.definition;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApproverRuleJsonParserTests {
    private final ApproverRuleJsonParser parser = new ApproverRuleJsonParser(new ObjectMapper());

    @Test
    void parsesBothStrictSchemaVersionOneRules() {
        assertThat(parser.parse("""
                {"schemaVersion":1,"type":"APPLICANT_DEPARTMENT_DUTY"}
                """, "DEPARTMENT_MANAGER"))
                .isEqualTo(new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"));
        assertThat(parser.parse("""
                {"schemaVersion":1,"type":"DIRECT_USER","userId":123}
                """, "DIRECT_USER"))
                .isEqualTo(new DirectUserRule(123));
        assertThat(parser.parse("""
                {"schemaVersion":1,"type":"DIRECT_USERS","userIds":[41,42]}
                """, "DIRECT_USERS"))
                .isEqualTo(new DirectUsersRule(java.util.List.of(41L, 42L)));
    }

    @Test
    void rejectsMissingUnknownAndWronglyTypedContractMembers() {
        rejects("{\"type\":\"DIRECT_USER\",\"userId\":1}", "DIRECT_USER");
        rejects("{\"schemaVersion\":2,\"type\":\"DIRECT_USER\",\"userId\":1}", "DIRECT_USER");
        rejects("{\"schemaVersion\":1}", "DIRECT_USER");
        rejects("{\"schemaVersion\":1,\"type\":\"OTHER\"}", "X");
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":1,\"extra\":true}", "DIRECT_USER");
        rejects("{\"schemaVersion\":1,\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":1}", "DIRECT_USER");
    }

    @Test
    void rejectsIllegalDirectUsersAndDutyKeyMismatches() {
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":0}", "DIRECT_USER");
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":1.5}", "DIRECT_USER");
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":\"1\"}", "DIRECT_USER");
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":1}", "DEPARTMENT_MANAGER");
        rejects("{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}", "DIRECT_USER");
        rejects("{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\",\"userId\":1}", "DEPARTMENT_MANAGER");
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USERS\",\"userIds\":[1]}", "DIRECT_USERS");
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USERS\",\"userIds\":[1,1]}", "DIRECT_USERS");
        rejects("{\"schemaVersion\":1,\"type\":\"DIRECT_USERS\",\"userIds\":[1,2]}", "DIRECT_USER");
    }

    private void rejects(String json, String dutyKey) {
        assertThatThrownBy(() -> parser.parse(json, dutyKey))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.INVALID_APPROVER_RULE);
    }
}
