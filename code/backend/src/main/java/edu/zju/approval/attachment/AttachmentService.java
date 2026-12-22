package edu.zju.approval.attachment;

import edu.zju.approval.authorization.ResourceAuthorizationService;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.config.SystemConfigurationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AttachmentService {
    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);
    private final AttachmentMapper mapper;
    private final LocalAttachmentStorage storage;
    private final ResourceAuthorizationService authorization;
    private final int cleanupLimit;
    private final SystemConfigurationService systemConfiguration;

    public AttachmentService(AttachmentMapper mapper, LocalAttachmentStorage storage,
                             ResourceAuthorizationService authorization,
                             @Value("${app.storage.cleanup-batch-size:100}") int cleanupLimit) {
        this(mapper, storage, authorization, cleanupLimit, null);
    }

    @Autowired
    public AttachmentService(AttachmentMapper mapper, LocalAttachmentStorage storage,
                             ResourceAuthorizationService authorization,
                             @Value("${app.storage.cleanup-batch-size:100}") int cleanupLimit,
                             SystemConfigurationService systemConfiguration) {
        this.mapper = mapper;
        this.storage = storage;
        this.authorization = authorization;
        this.cleanupLimit = Math.max(1, Math.min(cleanupLimit, 500));
        this.systemConfiguration = systemConfiguration;
    }

    @Transactional
    public AttachmentView upload(AuthenticatedUser actor, MultipartFile file) {
        requireActor(actor);
        LocalAttachmentStorage.StoredFile stored;
        try {
            stored = storage.store(file);
        } catch (AttachmentException ex) {
            throw ex;
        } catch (IOException ex) {
            throw failure(AttachmentException.Reason.STORAGE_UNAVAILABLE,
                    "attachment storage is unavailable");
        }
        try {
            var row = new AttachmentRow(actor.userId(), stored.storageKey(), stored.originalName(),
                    stored.mimeType(), stored.sizeBytes(), stored.sha256());
            if (mapper.insert(row) != 1 || row.getId() == null) {
                throw failure(AttachmentException.Reason.PERSISTENCE_CONFLICT,
                        "attachment metadata could not be saved");
            }
            deleteStoredFileAfterRollback(stored.storageKey());
            return new AttachmentView(row.getId(), stored.originalName(), stored.mimeType(),
                    stored.sizeBytes(), null, null, null, null, actor.fullName());
        } catch (RuntimeException ex) {
            deleteQuietly(stored.storageKey());
            throw ex;
        }
    }

    @Transactional
    public AttachmentView bind(AuthenticatedUser actor, long applicationId, AttachmentBindingRequest request) {
        var target = mapper.lockDraftTarget(applicationId).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "draft was not found"));
        requireDraftOwner(actor, target);
        AttachmentRecord attachment = mapper.lockById(request.attachmentId()).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "attachment was not found"));
        if (attachment.uploaderId() != actor.userId()) {
            throw failure(AttachmentException.Reason.ACCESS_DENIED, "attachment is not owned by the current user");
        }
        String purpose = request.purpose().name();
        if (request.purpose() == AttachmentBindingRequest.AttachmentPurpose.QUOTE) {
            if (!"PROCUREMENT".equals(target.applicationType()) || request.quoteId() == null
                    || mapper.findQuoteInApplication(applicationId, request.quoteId()).isEmpty()) {
                throw failure(AttachmentException.Reason.INVALID_BINDING,
                        "quote attachment must reference a quote in this draft");
            }
        } else if (request.quoteId() != null) {
            throw failure(AttachmentException.Reason.INVALID_BINDING,
                    "quoteId is only valid for a QUOTE attachment");
        }
        List<Long> owners = mapper.findBoundApplicationIds(attachment.id());
        if (!owners.isEmpty()) {
            if (owners.size() == 1 && owners.getFirst() == applicationId) {
                var existing = mapper.findByApplication(applicationId).stream()
                        .filter(row -> row.id() == attachment.id()).findFirst();
                if (existing.isPresent() && existing.get().purpose().equals(purpose)
                        && java.util.Objects.equals(existing.get().quoteId(), request.quoteId())) {
                    return existing.get();
                }
            }
            throw failure(AttachmentException.Reason.ALREADY_BOUND,
                    "attachment is already bound to an application");
        }
        requireWithinApplicationLimits(applicationId, attachment.sizeBytes());
        try {
            if (mapper.insertBind(applicationId, attachment.id(), purpose, request.quoteId()) != 1) {
                throw failure(AttachmentException.Reason.PERSISTENCE_CONFLICT,
                        "attachment binding could not be saved");
            }
        } catch (RuntimeException ex) {
            if (ex instanceof AttachmentException) throw ex;
            throw failure(AttachmentException.Reason.ALREADY_BOUND,
                    "attachment binding conflicted with another request");
        }
        return view(attachment, purpose, request.quoteId(), actor.fullName());
    }

    @Transactional
    public void bindField(AuthenticatedUser actor, long applicationId, long fieldId,
                          long attachmentId, int sequenceNo) {
        if (sequenceNo <= 0 || !mapper.isAttachmentField(applicationId, fieldId)) {
            throw failure(AttachmentException.Reason.INVALID_BINDING,
                    "attachment field does not belong to this application");
        }
        AttachmentView binding = bind(actor, applicationId, new AttachmentBindingRequest(attachmentId,
                AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null));
        if (binding.fieldId() != null) {
            if (binding.fieldId() != fieldId) throw failure(AttachmentException.Reason.ALREADY_BOUND,
                    "attachment is already assigned to another template field");
            return;
        }
        if (mapper.insertFieldAttachment(applicationId, fieldId, attachmentId, sequenceNo) != 1) {
            throw failure(AttachmentException.Reason.PERSISTENCE_CONFLICT,
                    "template attachment binding could not be saved");
        }
    }

    @Transactional
    public AttachmentView bindReceipt(AuthenticatedUser actor, long applicationId, ReceiptBindingRequest request) {
        var target = mapper.lockDraftTarget(applicationId).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "draft was not found"));
        requireDraftOwner(actor, target);
        if (!"REIMBURSEMENT".equals(target.applicationType())
                || mapper.findExpenseItemInApplication(applicationId, request.expenseItemId()).isEmpty()) {
            throw failure(AttachmentException.Reason.INVALID_BINDING,
                    "receipt must reference an expense item in this reimbursement draft");
        }
        AttachmentRecord attachment = mapper.lockById(request.attachmentId()).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "attachment was not found"));
        if (attachment.uploaderId() != actor.userId()) throw failure(AttachmentException.Reason.ACCESS_DENIED,
                "attachment is not owned by the current user");
        if (!mapper.findBoundApplicationIds(attachment.id()).isEmpty()) throw failure(
                AttachmentException.Reason.ALREADY_BOUND, "attachment is already bound to an application");
        requireWithinApplicationLimits(applicationId, attachment.sizeBytes());
        if (mapper.countExpenseAttachments(applicationId, request.expenseItemId())
                >= settings().maxAttachmentsPerExpense()) {
            throw failure(AttachmentException.Reason.LIMIT_EXCEEDED,
                    "expense attachment count exceeds the configured limit");
        }
        if (mapper.insertReceipt(applicationId, request.expenseItemId(), attachment.id(),
                request.receiptNo() == null ? null : request.receiptNo().trim()) != 1) {
            throw failure(AttachmentException.Reason.PERSISTENCE_CONFLICT, "receipt binding could not be saved");
        }
        return view(attachment, "RECEIPT", null, actor.fullName());
    }

    @Transactional
    public void unbindReceipt(AuthenticatedUser actor, long applicationId, long attachmentId) {
        var target = mapper.lockDraftTarget(applicationId).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "draft was not found"));
        requireDraftOwner(actor, target);
        if (mapper.deleteReceipt(applicationId, attachmentId) != 1) throw failure(
                AttachmentException.Reason.INVALID_BINDING, "receipt is not bound to this draft");
    }

    @Transactional
    public void clearDraftBindings(AuthenticatedUser actor, long applicationId) {
        var target = mapper.lockDraftTarget(applicationId).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "draft was not found"));
        requireDraftOwner(actor, target);
        mapper.deleteDraftBindings(applicationId);
    }

    @Transactional
    public void bindProcurement(AuthenticatedUser actor, long applicationId, List<Long> applicationAttachments,
                                List<edu.zju.approval.application.web.ProcurementQuoteRow> quotes,
                                List<List<Long>> quoteAttachments) {
        for (Long attachmentId : applicationAttachments == null ? List.<Long>of() : applicationAttachments) {
            bind(actor, applicationId, new AttachmentBindingRequest(attachmentId,
                    AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null));
        }
        for (int index = 0; index < quotes.size(); index++) {
            Long quoteId = quotes.get(index).getId();
            for (Long attachmentId : quoteAttachments.get(index)) {
                bind(actor, applicationId, new AttachmentBindingRequest(attachmentId,
                        AttachmentBindingRequest.AttachmentPurpose.QUOTE, quoteId));
            }
        }
    }

    @Transactional
    public void copyApplicationAttachments(long sourceApplicationId, long targetApplicationId,
                                           long targetUploaderId, java.util.Map<Long, Long> quoteIds) {
        List<AttachmentCopySource> sources = mapper.findCopySources(sourceApplicationId);
        var limits = settings();
        long totalBytes;
        try {
            totalBytes = sources.stream()
                    .mapToLong(AttachmentCopySource::sizeBytes)
                    .reduce(0, Math::addExact);
        } catch (ArithmeticException ex) {
            throw failure(AttachmentException.Reason.LIMIT_EXCEEDED,
                    "copied attachment total exceeds the configured limit");
        }
        if (sources.size() > limits.maxAttachmentsPerApplication()
                || totalBytes > limits.maxAttachmentTotalBytes()) {
            throw failure(AttachmentException.Reason.LIMIT_EXCEEDED,
                    "copied attachments exceed the configured application limit");
        }
        var expenseCounts = sources.stream().filter(source -> "RECEIPT".equals(source.purpose()))
                .collect(java.util.stream.Collectors.groupingBy(AttachmentCopySource::expenseSequence,
                        java.util.stream.Collectors.counting()));
        if (expenseCounts.values().stream().anyMatch(count -> count > limits.maxAttachmentsPerExpense())) {
            throw failure(AttachmentException.Reason.LIMIT_EXCEEDED,
                    "copied receipts exceed the configured expense limit");
        }
        for (AttachmentCopySource source : sources) {
            String copiedKey;
            try {
                copiedKey = storage.copy(source.storageKey(), source.sizeBytes(), source.sha256());
            } catch (IOException ex) {
                throw failure(AttachmentException.Reason.STORAGE_UNAVAILABLE,
                        "source attachment could not be copied");
            }
            try {
                var copy = new AttachmentRow(targetUploaderId, copiedKey, source.originalName(), source.mimeType(),
                        source.sizeBytes(), source.sha256());
                if (mapper.insert(copy) != 1 || copy.getId() == null) throw failure(
                        AttachmentException.Reason.PERSISTENCE_CONFLICT, "copied attachment metadata was not saved");
                deleteStoredFileAfterRollback(copiedKey);
                if ("RECEIPT".equals(source.purpose())) {
                    if (source.expenseSequence() == null || mapper.insertReceiptByExpenseSequence(
                            targetApplicationId, source.expenseSequence(), copy.getId(), source.receiptNo()) != 1) {
                        throw failure(AttachmentException.Reason.PERSISTENCE_CONFLICT,
                                "copied receipt could not be linked");
                    }
                    continue;
                }
                Long targetQuoteId = source.quoteId() == null ? null : quoteIds.get(source.quoteId());
                if (source.quoteId() != null && targetQuoteId == null) throw failure(
                        AttachmentException.Reason.PERSISTENCE_CONFLICT, "copied quote attachment has no target quote");
                if (mapper.insertBind(targetApplicationId, copy.getId(), source.purpose(), targetQuoteId) != 1) {
                    throw failure(AttachmentException.Reason.PERSISTENCE_CONFLICT,
                            "copied attachment could not be linked");
                }
                if (source.fieldId() != null && mapper.insertFieldAttachment(targetApplicationId, source.fieldId(),
                        copy.getId(), source.fieldSequence()) != 1) {
                    throw failure(AttachmentException.Reason.PERSISTENCE_CONFLICT,
                            "copied template attachment could not be linked");
                }
            } catch (RuntimeException ex) {
                deleteQuietly(copiedKey);
                throw ex;
            }
        }
    }

    @Transactional
    public void unbind(AuthenticatedUser actor, long applicationId, long attachmentId) {
        var target = mapper.lockDraftTarget(applicationId).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "draft was not found"));
        requireDraftOwner(actor, target);
        AttachmentRecord attachment = mapper.lockById(attachmentId).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "attachment was not found"));
        if (mapper.deleteBind(applicationId, attachmentId) != 1) {
            throw failure(AttachmentException.Reason.INVALID_BINDING,
                    "attachment is not bound to this draft");
        }
        // The metadata and file remain as an unbound temporary upload until controlled cleanup.
    }

    @Transactional(readOnly = true)
    public DownloadedAttachment download(AuthenticatedUser actor, long attachmentId) {
        requireActor(actor);
        AttachmentRecord attachment = mapper.findById(attachmentId).orElseThrow(() ->
                failure(AttachmentException.Reason.NOT_FOUND, "attachment was not found"));
        boolean referenced = mapper.hasAnyReference(attachmentId) != 0;
        if (referenced) {
            if (!authorization.canDownloadAttachment(attachmentId)) {
                throw failure(AttachmentException.Reason.NOT_FOUND, "attachment was not found");
            }
        } else if (attachment.uploaderId() != actor.userId()) {
            throw failure(AttachmentException.Reason.NOT_FOUND, "attachment was not found");
        }
        try {
            byte[] bytes = Files.readAllBytes(storage.path(attachment.storageKey()));
            if (bytes.length != attachment.sizeBytes()
                    || !MessageDigest.isEqual(attachment.sha256().getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                    sha256(bytes).getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
                throw failure(AttachmentException.Reason.STORAGE_UNAVAILABLE,
                        "attachment content does not match its metadata");
            }
            return new DownloadedAttachment(attachment.originalName(), attachment.mimeType(), bytes);
        } catch (IOException ex) {
            throw failure(AttachmentException.Reason.STORAGE_UNAVAILABLE,
                    "attachment content is unavailable");
        }
    }

    @Transactional(readOnly = true)
    public List<AttachmentView> listForApplication(long applicationId) {
        return mapper.findByApplication(applicationId);
    }

    @Transactional
    public int cleanupUnbound() {
        LocalDateTime cutoff = mapper.currentDatabaseTime().minusDays(7);
        List<AttachmentRecord> expired = mapper.findUnboundBefore(cutoff, cleanupLimit);
        int removed = 0;
        var pendingFileDeletion = new java.util.HashSet<String>();
        for (AttachmentRecord candidate : expired) {
            if (mapper.lockById(candidate.id()).isEmpty()) continue;
            if (mapper.deleteIfUnbound(candidate.id(), cutoff) == 1) {
                removed++;
                pendingFileDeletion.add(candidate.storageKey());
                deleteStoredFileAfterCommit(candidate.storageKey());
            }
        }
        try {
            var known = new java.util.HashSet<>(mapper.findAllStorageKeys());
            known.addAll(pendingFileDeletion);
            for (String key : storage.findGeneratedBefore(java.time.Instant.now().minus(java.time.Duration.ofDays(7)),
                    cleanupLimit)) {
                if (!known.contains(key)) {
                    storage.deleteGenerated(key);
                    removed++;
                }
            }
        } catch (IOException ex) {
            log.error("Unable to inspect orphan attachment files", ex);
        }
        return removed;
    }

    private static void requireDraftOwner(AuthenticatedUser actor, AttachmentDraftTarget target) {
        requireActor(actor);
        if (target.applicantId() != actor.userId()) {
            throw failure(AttachmentException.Reason.ACCESS_DENIED, "draft is not owned by the current user");
        }
        if (target.status() != edu.zju.approval.application.domain.ApplicationStatus.DRAFT) {
            throw failure(AttachmentException.Reason.NOT_DRAFT, "attachments can only change on a draft");
        }
    }
    private static void requireActor(AuthenticatedUser actor) {
        if (actor == null) {
            throw failure(AttachmentException.Reason.ACCESS_DENIED,
                    "authentication is required");
        }
    }
    private void requireWithinApplicationLimits(long applicationId, long additionalBytes) {
        var limits = settings();
        if (mapper.countApplicationAttachments(applicationId) >= limits.maxAttachmentsPerApplication()) {
            throw failure(AttachmentException.Reason.LIMIT_EXCEEDED,
                    "application attachment count exceeds the configured limit");
        }
        long total;
        try {
            total = Math.addExact(mapper.sumApplicationAttachmentBytes(applicationId), additionalBytes);
        } catch (ArithmeticException ex) {
            throw failure(AttachmentException.Reason.LIMIT_EXCEEDED,
                    "application attachment total exceeds the configured limit");
        }
        if (total > limits.maxAttachmentTotalBytes()) {
            throw failure(AttachmentException.Reason.LIMIT_EXCEEDED,
                    "application attachment total exceeds the configured limit");
        }
    }
    private SystemConfigurationService.Settings settings() {
        return systemConfiguration == null
                ? SystemConfigurationService.Settings.defaults() : systemConfiguration.current();
    }
    private static AttachmentView view(AttachmentRecord attachment, String purpose, Long quoteId,
                                       String uploaderName) {
        return new AttachmentView(attachment.id(), attachment.originalName(), attachment.mimeType(),
                attachment.sizeBytes(), attachment.createdAt(), purpose, quoteId, null, uploaderName);
    }
    private void deleteStoredFileAfterRollback(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) deleteQuietly(key);
            }
        });
    }
    private void deleteStoredFileAfterCommit(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteQuietly(key);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteQuietly(key);
            }
        });
    }

    private void deleteQuietly(String key) {
        try {
            storage.deleteGenerated(key);
        } catch (IOException ex) {
            log.error("Unable to remove generated attachment file {}", key, ex);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
    private static AttachmentException failure(AttachmentException.Reason reason, String message) {
        return new AttachmentException(reason, message);
    }

    public record DownloadedAttachment(String originalName, String mimeType, byte[] bytes) { }
}
