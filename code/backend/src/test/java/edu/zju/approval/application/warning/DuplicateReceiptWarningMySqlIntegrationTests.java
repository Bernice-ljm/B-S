package edu.zju.approval.application.warning;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.draft.ReimbursementReceipt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
@Transactional
class DuplicateReceiptWarningMySqlIntegrationTests {
    @Autowired DuplicateReceiptWarningService service;
    @Autowired DuplicateReceiptWarningMapper mapper;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("app.storage.attachment-root", () -> Path.of(
                System.getProperty("java.io.tmpdir"), "bs-duplicate-receipt-warning-tests").toString());
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @Test
    void realMySqlMatchesOnlyOtherSubmittedCandidateReceiptsAndKeepsEvidenceSeparate() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String receiptNo = "INV/" + suffix;
        String sharedHash = hex('a');
        long current = insertReimbursement(suffix + "-CURRENT", 2, 1, ApplicationStatus.DRAFT,
                receiptNo, sharedHash, true);
        insertReimbursement(suffix + "-PENDING-NO", 4, 2, ApplicationStatus.IN_APPROVAL,
                receiptNo, hex('b'), true);
        insertReimbursement(suffix + "-APPROVED-HASH", 2, 1, ApplicationStatus.APPROVED,
                "OTHER-" + suffix, sharedHash, true);
        insertReimbursement(suffix + "-APPROVED-BOTH", 4, 2, ApplicationStatus.APPROVED,
                receiptNo, sharedHash, true);
        insertReimbursement(suffix + "-DRAFT", 2, 1, ApplicationStatus.DRAFT,
                receiptNo, sharedHash, true);
        insertReimbursement(suffix + "-REJECTED", 2, 1, ApplicationStatus.REJECTED,
                receiptNo, sharedHash, true);
        insertReimbursement(suffix + "-WITHDRAWN", 2, 1, ApplicationStatus.WITHDRAWN,
                receiptNo, sharedHash, true);
        insertReimbursement(suffix + "-NO-MATCH", 2, 1, ApplicationStatus.APPROVED,
                "UNRELATED-" + suffix, hex('c'), true);
        insertReimbursement(suffix + "-NO-RECEIPT", 2, 1, ApplicationStatus.APPROVED,
                null, null, false);
        insertOrdinaryAttachment(suffix, sharedHash);

        ReimbursementReceipt currentReceipt = loadReceipt(current);
        DuplicateReceiptCheckView result = service.check(current, List.of(currentReceipt));

        assertThat(result.available()).isTrue();
        assertThat(result.warnings()).hasSize(1);
        var warning = result.warnings().getFirst();
        assertThat(warning.attachmentId()).isEqualTo(currentReceipt.attachmentId());
        assertThat(warning.candidateApplicationCount()).isEqualTo(3);
        assertThat(warning.matchReasons()).containsExactly(
                DuplicateReceiptMatchReason.RECEIPT_NO_MATCH,
                DuplicateReceiptMatchReason.FILE_HASH_MATCH);
        assertThat(warning.candidates()).extracting(DuplicateReceiptCheckView.CandidateSummary::status)
                .containsOnly(ApplicationStatus.IN_APPROVAL, ApplicationStatus.APPROVED);
        assertThat(warning.candidates()).anySatisfy(candidate ->
                assertThat(candidate.matchReasons()).containsExactly(
                        DuplicateReceiptMatchReason.RECEIPT_NO_MATCH,
                        DuplicateReceiptMatchReason.FILE_HASH_MATCH));

        assertThat(mapper.findByReceiptNumbers(List.of(receiptNo), current, 1_001))
                .extracting(DuplicateReceiptCandidateRow::status)
                .containsOnly(ApplicationStatus.IN_APPROVAL, ApplicationStatus.APPROVED);
        assertThat(mapper.findByFileHashes(List.of(sharedHash), current, 1_001))
                .extracting(DuplicateReceiptCandidateRow::status)
                .containsOnly(ApplicationStatus.APPROVED);
    }

    @Test
    void realMySqlUsesExactTrimmedNumberAndDoesNotTreatOrdinaryAttachmentsAsReceipts() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long current = insertReimbursement(suffix + "-CURRENT", 2, 1, ApplicationStatus.DRAFT,
                "INV-01/A", hex('d'), true);
        insertReimbursement(suffix + "-CASE", 4, 2, ApplicationStatus.APPROVED,
                "inv-01/a", hex('e'), true);
        insertReimbursement(suffix + "-SEPARATOR", 4, 2, ApplicationStatus.APPROVED,
                "INV01A", hex('f'), true);
        insertOrdinaryAttachment(suffix, hex('d'));

        DuplicateReceiptCheckView result = service.check(current, List.of(loadReceipt(current)));

        assertThat(result.available()).isTrue();
        assertThat(result.warnings()).isEmpty();
        assertThat(mapper.findByReceiptNumbers(List.of("INV-01/A"), current, 1_001)).isEmpty();
        assertThat(mapper.findByFileHashes(List.of(hex('d')), current, 1_001)).isEmpty();
    }

    private long insertReimbursement(String key, long applicantId, long departmentId,
                                     ApplicationStatus status, String receiptNo, String sha256,
                                     boolean withReceipt) {
        LocalDateTime submittedAt = status == ApplicationStatus.DRAFT ? null
                : LocalDateTime.of(2026, 12, 17, 12, 0);
        jdbc.update("INSERT INTO applications (application_no,application_type,applicant_id,department_id,title," +
                        "status,total_amount_minor,submitted_at) VALUES (?,'REIMBURSEMENT',?,?,?, ?,100,?)",
                "DRW-" + key, applicantId, departmentId, "Duplicate warning " + key,
                status.name(), submittedAt);
        long applicationId = jdbc.queryForObject("SELECT id FROM applications WHERE application_no=?",
                Long.class, "DRW-" + key);
        jdbc.update("INSERT INTO reimbursement_details " +
                        "(application_id,source_application_id,explanation,budget_policy_snapshot) " +
                        "VALUES (?,NULL,'fixture','WARN_ONLY')", applicationId);
        jdbc.update("INSERT INTO expense_items " +
                        "(reimbursement_id,expense_type,incurred_at,amount_minor,purpose," +
                        "no_receipt_exception,exception_reason,sequence_no) VALUES " +
                        "(?,'OTHER',?,100,'fixture',?,?,1)",
                applicationId, LocalDate.of(2026, 12, 16), !withReceipt,
                withReceipt ? null : "No receipt fixture");
        if (!withReceipt) return applicationId;
        long expenseId = jdbc.queryForObject(
                "SELECT id FROM expense_items WHERE reimbursement_id=? AND sequence_no=1",
                Long.class, applicationId);
        String storageKey = "duplicate-warning/" + key + ".pdf";
        jdbc.update("INSERT INTO attachments " +
                        "(uploader_id,storage_key,original_name,mime_type,size_bytes,sha256) " +
                        "VALUES (?,?,?,'application/pdf',100,?)",
                applicantId, storageKey, key + ".pdf", sha256);
        long attachmentId = jdbc.queryForObject("SELECT id FROM attachments WHERE storage_key=?",
                Long.class, storageKey);
        jdbc.update("INSERT INTO item_receipts " +
                        "(expense_item_id,attachment_id,reimbursement_id,receipt_no) VALUES (?,?,?,?)",
                expenseId, attachmentId, applicationId, receiptNo);
        return applicationId;
    }

    private void insertOrdinaryAttachment(String suffix, String sha256) {
        jdbc.update("INSERT INTO attachments " +
                        "(uploader_id,storage_key,original_name,mime_type,size_bytes,sha256) " +
                        "VALUES (2,?,?,'application/pdf',100,?)",
                "duplicate-warning/ordinary-" + suffix + ".pdf", "ordinary.pdf", sha256);
    }

    private ReimbursementReceipt loadReceipt(long reimbursementId) {
        return jdbc.queryForObject("SELECT r.expense_item_id,r.attachment_id,r.reimbursement_id,r.receipt_no," +
                        "a.uploader_id,a.original_name,a.mime_type,a.size_bytes,a.sha256,a.created_at,u.full_name " +
                        "FROM item_receipts r JOIN attachments a ON a.id=r.attachment_id " +
                        "JOIN users u ON u.id=a.uploader_id WHERE r.reimbursement_id=?",
                (rs, row) -> new ReimbursementReceipt(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                        rs.getString(4), rs.getLong(5), rs.getString(6), rs.getString(7), rs.getLong(8),
                        rs.getString(9), rs.getTimestamp(10).toLocalDateTime(), rs.getString(11)),
                reimbursementId);
    }

    private static String hex(char value) {
        return String.valueOf(value).repeat(64);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
