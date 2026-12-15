package edu.zju.approval.workflow.action;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class WorkbenchMapperContractTests {
    @Test
    void applicationListCountAndRowsShareApplicantAndFilterScope() throws Exception {
        String xml = Files.readString(Path.of("src/main/resources/mapper/application/ApplicationPortalMapper.xml"));
        String count = select(xml, "countMine");
        String rows = select(xml, "findMine");

        for (String required : new String[]{"a.applicant_id = #{applicantId}", "applicationType != null",
                "keyword != null", "a.submitted_at &gt;= #{submittedFrom}", "a.submitted_at &lt; #{submittedTo}"}) {
            assertThat(count).contains(required);
            assertThat(rows).contains(required);
        }
        assertThat(rows).contains("ORDER BY a.created_at DESC, a.id DESC");
    }

    @Test
    void pendingCountAndRowsRequireTheSameActionableTaskChain() throws Exception {
        String xml = Files.readString(Path.of("src/main/resources/mapper/workflow/WorkflowWriteMapper.xml"));
        String count = select(xml, "countPendingTasks");
        String rows = select(xml, "findPendingTasks");

        for (String required : new String[]{"t.assignee_id = #{assigneeId}", "t.status = 'PENDING'",
                "n.status = 'PENDING'", "i.status = 'PENDING'", "a.status = 'IN_APPROVAL'",
                "i.current_node_id = n.id", "createdFrom != null"}) {
            assertThat(count).contains(required);
            assertThat(rows).contains(required);
        }
        assertThat(rows).contains("ORDER BY t.created_at DESC, t.id DESC");
    }

    @Test
    void handledCountAndRowsUseActorTerminalTaskStatusAndActualActionTime() throws Exception {
        String xml = Files.readString(Path.of("src/main/resources/mapper/workflow/WorkflowWriteMapper.xml"));
        String count = select(xml, "countHandledTasks");
        String rows = select(xml, "findHandledTasks");

        for (String required : new String[]{"t.assignee_id = #{actorId}",
                "t.status IN ('APPROVED','REJECTED')", "t.acted_at IS NOT NULL",
                "actedFrom != null", "t.acted_at &gt;= #{actedFrom}", "t.acted_at &lt; #{actedTo}"}) {
            assertThat(count).contains(required);
            assertThat(rows).contains(required);
        }
        assertThat(rows).contains("ORDER BY t.acted_at DESC, t.id DESC");
    }

    private static String select(String xml, String id) {
        String marker = "<select id=\"" + id + "\"";
        int start = xml.indexOf(marker);
        int end = xml.indexOf("</select>", start);
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return xml.substring(start, end);
    }
}
