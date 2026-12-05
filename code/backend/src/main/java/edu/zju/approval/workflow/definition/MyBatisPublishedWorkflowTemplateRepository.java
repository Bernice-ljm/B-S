package edu.zju.approval.workflow.definition;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
@Transactional(readOnly = true)
public class MyBatisPublishedWorkflowTemplateRepository implements PublishedWorkflowTemplateRepository {
    private final PublishedWorkflowTemplateMapper mapper;

    public MyBatisPublishedWorkflowTemplateRepository(PublishedWorkflowTemplateMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<PublishedTemplateDefinitionData> findByVersionId(long templateVersionId) {
        if (templateVersionId <= 0) {
            throw new IllegalArgumentException("template version id must be positive");
        }
        return mapper.findHeader(templateVersionId).map(header -> new PublishedTemplateDefinitionData(
                header, mapper.findDepartmentIds(templateVersionId), mapper.findFields(templateVersionId),
                mapper.findNodes(templateVersionId)));
    }
}
