package edu.zju.approval.workflow.definition;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface PublishedWorkflowTemplateMapper {
    Optional<PublishedTemplateHeader> findHeader(@Param("templateVersionId") long templateVersionId);
    List<Long> findDepartmentIds(@Param("templateVersionId") long templateVersionId);
    List<PublishedTemplateFieldRow> findFields(@Param("templateVersionId") long templateVersionId);
    List<PublishedTemplateNodeRow> findNodes(@Param("templateVersionId") long templateVersionId);
}
