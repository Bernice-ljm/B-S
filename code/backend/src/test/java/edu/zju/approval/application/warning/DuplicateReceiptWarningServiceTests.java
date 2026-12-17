package edu.zju.approval.application.warning;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.draft.ReimbursementReceipt;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DuplicateReceiptWarningServiceTests {
    private final DuplicateReceiptWarningMapper mapper = mock(DuplicateReceiptWarningMapper.class);
    private final DuplicateReceiptWarningService service = new DuplicateReceiptWarningService(mapper);

    @Test
    void aggregatesReceiptNumberAndFileHashWithoutExposingCandidateIds() {
        ReimbursementReceipt current = receipt(101, " INV-001 ", "a".repeat(64));
        LocalDateTime submittedAt = LocalDateTime.of(2026, 12, 17, 10, 0);
        when(mapper.findByReceiptNumbers(List.of("INV-001"), 50, 1_001)).thenReturn(List.of(
                candidate(701, ApplicationStatus.IN_APPROVAL, submittedAt, "INV-001", null)));
        when(mapper.findByFileHashes(List.of("a".repeat(64)), 50, 1_001)).thenReturn(List.of(
                candidate(701, ApplicationStatus.IN_APPROVAL, submittedAt, null, "a".repeat(64)),
                candidate(702, ApplicationStatus.APPROVED, submittedAt.minusDays(1), null, "a".repeat(64))));

        DuplicateReceiptCheckView result = service.check(50, List.of(current));

        assertThat(result.available()).isTrue();
        assertThat(result.warnings()).hasSize(1);
        var warning = result.warnings().getFirst();
        assertThat(warning.attachmentId()).isEqualTo(101);
        assertThat(warning.matchReasons()).containsExactly(
                DuplicateReceiptMatchReason.RECEIPT_NO_MATCH,
                DuplicateReceiptMatchReason.FILE_HASH_MATCH);
        assertThat(warning.candidateApplicationCount()).isEqualTo(2);
        assertThat(warning.candidates()).extracting(DuplicateReceiptCheckView.CandidateSummary::status)
                .containsExactly(ApplicationStatus.IN_APPROVAL, ApplicationStatus.APPROVED);
        assertThat(warning.candidates().getFirst().matchReasons()).containsExactly(
                DuplicateReceiptMatchReason.RECEIPT_NO_MATCH,
                DuplicateReceiptMatchReason.FILE_HASH_MATCH);
    }

    @Test
    void keepsExistingTrimOnlyReceiptNumberSemanticsAndIgnoresBlankNumbers() {
        assertThat(DuplicateReceiptWarningService.normalizeReceiptNo("  INV-01/A  ")).isEqualTo("INV-01/A");
        assertThat(DuplicateReceiptWarningService.normalizeReceiptNo("inv-01/a")).isEqualTo("inv-01/a");
        assertThat(DuplicateReceiptWarningService.normalizeReceiptNo("  ")).isNull();

        ReimbursementReceipt current = receipt(102, "  ", null);
        DuplicateReceiptCheckView result = service.check(51, List.of(current));

        assertThat(result.available()).isTrue();
        assertThat(result.warnings()).isEmpty();
        verify(mapper, never()).findByReceiptNumbers(anyList(), eq(51L), anyInt());
        verify(mapper, never()).findByFileHashes(anyList(), eq(51L), anyInt());
    }

    @Test
    void mapsSharedIdentityToEachCurrentReceiptWithoutDuplicateCandidates() {
        String hash = "b".repeat(64);
        LocalDateTime submittedAt = LocalDateTime.of(2026, 12, 16, 9, 0);
        when(mapper.findByReceiptNumbers(List.of("R-2"), 52, 1_001)).thenReturn(List.of(
                candidate(801, ApplicationStatus.APPROVED, submittedAt, "R-2", null),
                candidate(801, ApplicationStatus.APPROVED, submittedAt, "R-2", null)));
        when(mapper.findByFileHashes(List.of(hash), 52, 1_001)).thenReturn(List.of());

        DuplicateReceiptCheckView result = service.check(52, List.of(
                receipt(201, "R-2", hash), receipt(202, "R-2", hash)));

        assertThat(result.warnings()).hasSize(2);
        assertThat(result.warnings()).allSatisfy(warning -> {
            assertThat(warning.candidateApplicationCount()).isEqualTo(1);
            assertThat(warning.matchReasons()).containsExactly(DuplicateReceiptMatchReason.RECEIPT_NO_MATCH);
        });
    }

    @Test
    void reportsUnavailableInsteadOfPretendingNoMatchesOnQueryFailureOrOverflow() {
        ReimbursementReceipt current = receipt(103, "R-3", "c".repeat(64));
        when(mapper.findByReceiptNumbers(anyList(), eq(53L), anyInt()))
                .thenThrow(new DataAccessResourceFailureException("offline"));

        DuplicateReceiptCheckView failed = service.check(53, List.of(current));

        assertThat(failed.available()).isFalse();
        assertThat(failed.warnings()).isEmpty();
        assertThat(failed.message()).contains("unavailable");

        List<DuplicateReceiptCandidateRow> overflow = new ArrayList<>();
        for (int index = 0; index < DuplicateReceiptWarningService.MAX_CANDIDATE_ROWS; index++) {
            overflow.add(candidate(900 + index, ApplicationStatus.APPROVED,
                    LocalDateTime.of(2026, 1, 1, 0, 0), "R-3", null));
        }
        when(mapper.findByReceiptNumbers(anyList(), eq(54L), anyInt())).thenReturn(overflow);
        when(mapper.findByFileHashes(anyList(), eq(54L), anyInt())).thenReturn(List.of());

        DuplicateReceiptCheckView bounded = service.check(54, List.of(current));

        assertThat(bounded.available()).isFalse();
        assertThat(bounded.warnings()).isEmpty();
    }

    private static ReimbursementReceipt receipt(long attachmentId, String receiptNo, String sha256) {
        return new ReimbursementReceipt(1, attachmentId, 50, receiptNo, 2,
                "receipt.pdf", "application/pdf", 100, sha256,
                LocalDateTime.of(2026, 12, 17, 8, 0), "Applicant");
    }

    private static DuplicateReceiptCandidateRow candidate(long applicationId, ApplicationStatus status,
                                                           LocalDateTime submittedAt, String receiptNo,
                                                           String sha256) {
        return new DuplicateReceiptCandidateRow(applicationId, status, submittedAt, receiptNo, sha256);
    }
}
