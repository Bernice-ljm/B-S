package edu.zju.approval.application.warning;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DuplicateReceiptWarningMapper {
    List<DuplicateReceiptCandidateRow> findByReceiptNumbers(
            @Param("receiptNumbers") List<String> receiptNumbers,
            @Param("currentReimbursementId") long currentReimbursementId,
            @Param("limit") int limit);

    List<DuplicateReceiptCandidateRow> findByFileHashes(
            @Param("fileHashes") List<String> fileHashes,
            @Param("currentReimbursementId") long currentReimbursementId,
            @Param("limit") int limit);
}
