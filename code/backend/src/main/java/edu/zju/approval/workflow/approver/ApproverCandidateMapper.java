package edu.zju.approval.workflow.approver;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ApproverCandidateMapper {
    List<ApproverCandidateRecord> findEffectiveAssignments(
            @Param("departmentId") long departmentId,
            @Param("dutyKey") String dutyKey,
            @Param("effectiveAt") LocalDateTime effectiveAt);
}
