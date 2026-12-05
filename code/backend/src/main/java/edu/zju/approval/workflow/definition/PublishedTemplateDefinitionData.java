package edu.zju.approval.workflow.definition;

import java.util.List;

public record PublishedTemplateDefinitionData(PublishedTemplateHeader header,
                                              List<Long> departmentIds,
                                              List<PublishedTemplateFieldRow> fields,
                                              List<PublishedTemplateNodeRow> nodes) {
    public PublishedTemplateDefinitionData {
        departmentIds = List.copyOf(departmentIds);
        fields = List.copyOf(fields);
        nodes = List.copyOf(nodes);
    }
}
