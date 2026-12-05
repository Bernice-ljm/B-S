package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.domain.ApplicationType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class WorkflowDefinitionResolver {
    private final FixedWorkflowRegistry fixedRegistry;
    private final PublishedWorkflowTemplateRepository templateRepository;
    private final PublishedWorkflowTemplateAdapter templateAdapter;

    public WorkflowDefinitionResolver(FixedWorkflowRegistry fixedRegistry,
                                      PublishedWorkflowTemplateRepository templateRepository,
                                      PublishedWorkflowTemplateAdapter templateAdapter) {
        this.fixedRegistry = fixedRegistry;
        this.templateRepository = templateRepository;
        this.templateAdapter = templateAdapter;
    }

    public WorkflowPlanDefinition resolveForNewSubmission(ApplicationType businessType,
                                                          Long templateVersionId,
                                                          long applicantDepartmentId) {
        if (businessType == null) {
            invalid("business type is required");
        }
        if (businessType != ApplicationType.CUSTOM) {
            if (templateVersionId != null) {
                invalid("fixed workflow must not provide a template version id");
            }
            return fixedRegistry.currentFor(businessType);
        }
        if (templateVersionId == null || templateVersionId <= 0) {
            invalid("CUSTOM workflow requires a positive template version id");
        }
        var data = templateRepository.findByVersionId(templateVersionId)
                .orElseThrow(() -> new WorkflowDefinitionException(
                        WorkflowDefinitionException.Reason.NOT_FOUND,
                        "template version not found: " + templateVersionId));
        return templateAdapter.adaptForNewSubmission(data, applicantDepartmentId);
    }

    public WorkflowPlanDefinition resolveFixedVersion(ApplicationType businessType, String versionKey) {
        if (businessType == null || businessType == ApplicationType.CUSTOM || versionKey == null) {
            invalid("fixed business type and explicit version key are required");
        }
        var definition = fixedRegistry.getByVersionKey(versionKey);
        if (definition.businessType() != businessType) {
            invalid("fixed version does not match business type");
        }
        return definition;
    }

    private static void invalid(String message) {
        throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.INVALID_RESOLUTION_REQUEST,
                message);
    }
}
