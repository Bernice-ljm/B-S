package edu.zju.approval.application.warning;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.draft.ReimbursementReceipt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class DuplicateReceiptWarningService {
    private static final Logger log = LoggerFactory.getLogger(DuplicateReceiptWarningService.class);
    static final int MAX_CANDIDATE_ROWS = 1_001;

    private final DuplicateReceiptWarningMapper mapper;

    public DuplicateReceiptWarningService(DuplicateReceiptWarningMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public DuplicateReceiptCheckView check(long reimbursementId, List<ReimbursementReceipt> receipts) {
        if (reimbursementId <= 0 || receipts == null || receipts.isEmpty()) {
            return DuplicateReceiptCheckView.available(List.of());
        }

        Map<String, Set<Long>> attachmentsByReceiptNo = new LinkedHashMap<>();
        Map<String, Set<Long>> attachmentsByHash = new LinkedHashMap<>();
        Set<Long> currentAttachmentIds = new LinkedHashSet<>();
        for (ReimbursementReceipt receipt : receipts) {
            currentAttachmentIds.add(receipt.attachmentId());
            String receiptNo = normalizeReceiptNo(receipt.receiptNo());
            if (receiptNo != null) {
                attachmentsByReceiptNo.computeIfAbsent(receiptNo, ignored -> new LinkedHashSet<>())
                        .add(receipt.attachmentId());
            }
            if (receipt.sha256() != null && !receipt.sha256().isBlank()) {
                attachmentsByHash.computeIfAbsent(receipt.sha256(), ignored -> new LinkedHashSet<>())
                        .add(receipt.attachmentId());
            }
        }

        try {
            List<DuplicateReceiptCandidateRow> numberMatches = attachmentsByReceiptNo.isEmpty()
                    ? List.of() : mapper.findByReceiptNumbers(List.copyOf(attachmentsByReceiptNo.keySet()),
                    reimbursementId, MAX_CANDIDATE_ROWS);
            List<DuplicateReceiptCandidateRow> hashMatches = attachmentsByHash.isEmpty()
                    ? List.of() : mapper.findByFileHashes(List.copyOf(attachmentsByHash.keySet()),
                    reimbursementId, MAX_CANDIDATE_ROWS);
            if (numberMatches.size() >= MAX_CANDIDATE_ROWS || hashMatches.size() >= MAX_CANDIDATE_ROWS) {
                log.warn("Duplicate receipt candidate check exceeded its bounded result set for reimbursement {}",
                        reimbursementId);
                return DuplicateReceiptCheckView.unavailable();
            }

            Map<Long, Map<Long, CandidateAccumulator>> matches = new LinkedHashMap<>();
            addNumberMatches(matches, attachmentsByReceiptNo, numberMatches);
            addHashMatches(matches, attachmentsByHash, hashMatches);
            return DuplicateReceiptCheckView.available(toWarnings(matches, currentAttachmentIds));
        } catch (DataAccessException exception) {
            log.warn("Duplicate receipt candidate check failed for reimbursement {}", reimbursementId, exception);
            return DuplicateReceiptCheckView.unavailable();
        }
    }

    static String normalizeReceiptNo(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private static void addNumberMatches(Map<Long, Map<Long, CandidateAccumulator>> matches,
                                         Map<String, Set<Long>> attachmentsByReceiptNo,
                                         List<DuplicateReceiptCandidateRow> candidates) {
        for (DuplicateReceiptCandidateRow candidate : candidates) {
            String normalized = normalizeReceiptNo(candidate.receiptNo());
            Set<Long> attachmentIds = normalized == null ? null : attachmentsByReceiptNo.get(normalized);
            if (attachmentIds == null) continue;
            for (Long attachmentId : attachmentIds) {
                candidate(matches, attachmentId, candidate)
                        .reasons.add(DuplicateReceiptMatchReason.RECEIPT_NO_MATCH);
            }
        }
    }

    private static void addHashMatches(Map<Long, Map<Long, CandidateAccumulator>> matches,
                                       Map<String, Set<Long>> attachmentsByHash,
                                       List<DuplicateReceiptCandidateRow> candidates) {
        for (DuplicateReceiptCandidateRow candidate : candidates) {
            Set<Long> attachmentIds = attachmentsByHash.get(candidate.sha256());
            if (attachmentIds == null) continue;
            for (Long attachmentId : attachmentIds) {
                candidate(matches, attachmentId, candidate)
                        .reasons.add(DuplicateReceiptMatchReason.FILE_HASH_MATCH);
            }
        }
    }

    private static CandidateAccumulator candidate(Map<Long, Map<Long, CandidateAccumulator>> matches,
                                                  long currentAttachmentId,
                                                  DuplicateReceiptCandidateRow candidate) {
        return matches.computeIfAbsent(currentAttachmentId, ignored -> new LinkedHashMap<>())
                .computeIfAbsent(candidate.candidateApplicationId(), ignored ->
                        new CandidateAccumulator(candidate.status(), candidate.submittedAt()));
    }

    private static List<DuplicateReceiptCheckView.Warning> toWarnings(
            Map<Long, Map<Long, CandidateAccumulator>> matches, Set<Long> currentAttachmentIds) {
        List<DuplicateReceiptCheckView.Warning> warnings = new ArrayList<>();
        for (Long attachmentId : currentAttachmentIds) {
            Map<Long, CandidateAccumulator> candidates = matches.get(attachmentId);
            if (candidates == null || candidates.isEmpty()) continue;
            EnumSet<DuplicateReceiptMatchReason> warningReasons = EnumSet.noneOf(
                    DuplicateReceiptMatchReason.class);
            List<DuplicateReceiptCheckView.CandidateSummary> summaries = candidates.values().stream()
                    .sorted(Comparator.comparing(CandidateAccumulator::submittedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .map(candidate -> {
                        warningReasons.addAll(candidate.reasons);
                        return new DuplicateReceiptCheckView.CandidateSummary(candidate.status,
                                candidate.submittedAt, orderedReasons(candidate.reasons));
                    }).toList();
            warnings.add(new DuplicateReceiptCheckView.Warning(attachmentId,
                    orderedReasons(warningReasons), summaries.size(), summaries));
        }
        return List.copyOf(warnings);
    }

    private static List<DuplicateReceiptMatchReason> orderedReasons(
            Set<DuplicateReceiptMatchReason> reasons) {
        return List.of(DuplicateReceiptMatchReason.values()).stream().filter(reasons::contains).toList();
    }

    private static final class CandidateAccumulator {
        private final ApplicationStatus status;
        private final LocalDateTime submittedAt;
        private final EnumSet<DuplicateReceiptMatchReason> reasons = EnumSet.noneOf(
                DuplicateReceiptMatchReason.class);

        private CandidateAccumulator(ApplicationStatus status, LocalDateTime submittedAt) {
            this.status = status;
            this.submittedAt = submittedAt;
        }

        private LocalDateTime submittedAt() {
            return submittedAt;
        }
    }
}
