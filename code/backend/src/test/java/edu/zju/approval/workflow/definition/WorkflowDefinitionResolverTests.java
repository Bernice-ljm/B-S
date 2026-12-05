package edu.zju.approval.workflow.definition;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.WorkflowTemplateStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowDefinitionResolverTests {
    private final PublishedWorkflowTemplateAdapter adapter =
            new PublishedWorkflowTemplateAdapter(new ObjectMapper());

    @Test
    void dispatchesFixedAndCustomDefinitionsWithoutRuntimeWork() {
        PublishedWorkflowTemplateRepository repository = id -> Optional.of(validData(id));
        var resolver = new WorkflowDefinitionResolver(new DefaultFixedWorkflowRegistry(), repository, adapter);

        assertThat(resolver.resolveForNewSubmission(ApplicationType.PROCUREMENT, null, 1)
                .businessType()).isEqualTo(ApplicationType.PROCUREMENT);
        assertThat(resolver.resolveForNewSubmission(ApplicationType.CUSTOM, 20L, 1)
                .versionReference()).isEqualTo(new TemplateWorkflowVersionReference(10, 20, 1));
        assertThat(resolver.resolveFixedVersion(ApplicationType.TRAVEL,
                DefaultFixedWorkflowRegistry.TRAVEL_V1).businessType()).isEqualTo(ApplicationType.TRAVEL);
    }

    @Test
    void rejectsInvalidSourceCombinationsAndMissingVersions() {
        var resolver = new WorkflowDefinitionResolver(new DefaultFixedWorkflowRegistry(),
                id -> Optional.empty(), adapter);
        assertThatThrownBy(() -> resolver.resolveForNewSubmission(ApplicationType.TRAVEL, 2L, 1))
                .isInstanceOf(WorkflowDefinitionException.class);
        assertThatThrownBy(() -> resolver.resolveForNewSubmission(ApplicationType.CUSTOM, null, 1))
                .isInstanceOf(WorkflowDefinitionException.class);
        assertThatThrownBy(() -> resolver.resolveForNewSubmission(ApplicationType.CUSTOM, 2L, 1))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.NOT_FOUND);
        assertThatThrownBy(() -> resolver.resolveFixedVersion(ApplicationType.PROCUREMENT,
                DefaultFixedWorkflowRegistry.TRAVEL_V1))
                .isInstanceOf(WorkflowDefinitionException.class);
    }

    private static PublishedTemplateDefinitionData validData(long versionId) {
        var header = new PublishedTemplateHeader(10, "T", "Template", WorkflowTemplateStatus.PUBLISHED,
                versionId, 1, WorkflowTemplateStatus.PUBLISHED, DepartmentScope.ALL_DEPARTMENTS,
                LocalDateTime.now());
        return new PublishedTemplateDefinitionData(header, List.of(), List.of(), List.of(
                node(1, versionId, 31), node(2, versionId, 32)));
    }

    private static PublishedTemplateNodeRow node(int sequence, long versionId, long id) {
        return new PublishedTemplateNodeRow(id, versionId, sequence, "Node " + sequence, "SINGLE",
                "DEPARTMENT_MANAGER",
                "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}", null);
    }
}
