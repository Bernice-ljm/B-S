package edu.zju.approval.workflow.definition;

import java.util.Optional;

public interface PublishedWorkflowTemplateRepository {
    Optional<PublishedTemplateDefinitionData> findByVersionId(long templateVersionId);
}
