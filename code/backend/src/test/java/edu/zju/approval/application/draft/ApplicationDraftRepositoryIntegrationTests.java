package edu.zju.approval.application.draft;

import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
@Import(ApplicationDraftRepositoryIntegrationTests.QueryCounterConfiguration.class)
@Transactional
class ApplicationDraftRepositoryIntegrationTests {
    private static final AtomicLong IDS = new AtomicLong(Instant.now().toEpochMilli() * 10_000);

    @Autowired private ApplicationDraftRepository repository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DraftQueryCounter queryCounter;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @Test
    void readsProcurementV4FieldsChildrenAndAttachmentMetadataInFiveQueries() {
        long app = nextId();
        insertApplication(app, "PROCUREMENT", null, null, null, 12_345L);
        jdbc.update("""
                INSERT INTO procurement_details
                    (application_id, reason, expected_date, budget_minor, single_source, single_source_reason)
                VALUES (?, 'Equipment', '2026-12-20', 20000, TRUE, 'Only compatible supplier')
                """, app);
        jdbc.update("""
                INSERT INTO procurement_items
                    (id, procurement_id, item_name, specification, quantity, unit,
                     unit_price_minor, line_total_minor, sequence_no)
                VALUES (?, ?, 'Device', NULL, 1.500, 'piece', 1000, 1500, 2),
                       (?, ?, 'Cable', 'USB-C', 2.000, 'piece', 500, 1000, 1)
                """, app + 1, app, app + 2, app);
        jdbc.update("""
                INSERT INTO procurement_quotes
                    (id, procurement_id, supplier_name, quote_total_minor, quoted_at,
                     is_selected, selection_reason, purchase_url)
                VALUES (?, ?, 'Supplier B', 11000, '2026-11-20', FALSE, NULL, NULL),
                       (?, ?, 'Supplier A', 12000, '2026-11-19', TRUE, 'Preferred warranty',
                        'https://supplier.example/item')
                """, app + 10, app, app + 11, app);
        jdbc.update("UPDATE procurement_details SET chosen_quote_id = ? WHERE application_id = ?",
                app + 11, app);
        insertAttachment(app + 20, "procurement");
        jdbc.update("""
                INSERT INTO attachment_binds (application_id, attachment_id, purpose, quote_id)
                VALUES (?, ?, 'QUOTE', ?)
                """, app, app + 20, app + 11);

        queryCounter.reset();
        var aggregate = repository.getDraft(app);

        assertThat(queryCounter.count()).isEqualTo(5);
        assertThat(aggregate.application().remarks()).isNull();
        assertThat(aggregate.application().totalAmountMinor()).isEqualTo(12_345L);
        var draft = (ProcurementDraft) aggregate.content();
        assertThat(draft.details().singleSource()).isTrue();
        assertThat(draft.details().singleSourceReason()).isEqualTo("Only compatible supplier");
        assertThat(draft.items()).extracting(ProcurementItem::sequenceNo).containsExactly(1, 2);
        assertThat(draft.items().getFirst().quantity()).isEqualByComparingTo(new BigDecimal("2.000"));
        assertThat(draft.quotes()).extracting(ProcurementQuote::id)
                .containsExactly(app + 11, app + 10);
        assertThat(draft.quotes().getFirst().purchaseUrl())
                .isEqualTo("https://supplier.example/item");
        assertThat(draft.attachments()).singleElement().satisfies(attachment -> {
            assertThat(attachment.purpose()).isEqualTo(AttachmentPurpose.QUOTE);
            assertThat(attachment.quoteId()).isEqualTo(app + 11);
            assertThat(attachment.originalName()).isEqualTo("procurement.pdf");
        });

        long empty = nextId();
        insertApplication(empty, "PROCUREMENT", null, "optional remarks", null, null);
        jdbc.update("""
                INSERT INTO procurement_details
                    (application_id, reason, expected_date, budget_minor, single_source, single_source_reason)
                VALUES (?, 'Draft', '2026-12-21', 0, NULL, NULL)
                """, empty);
        assertThat(((ProcurementDraft) repository.getDraft(empty).content()).quotes()).isEmpty();
    }

    @Test
    void readsTravelTransportAndCompanionsInStableOrderAndPreservesNulls() {
        long app = nextId();
        insertApplication(app, "TRAVEL", null, "travel remarks", null, null);
        jdbc.update("""
                INSERT INTO travel_details
                    (application_id, purpose, origin, destination, start_at, end_at,
                     budget_minor, duration_days, transport_mode, transport_mode_note)
                VALUES (?, 'Conference', 'Hangzhou', 'Shanghai',
                        '2026-12-01 08:00:00.000', '2026-12-03 20:00:00.000',
                        50000, 3, 'OTHER', 'Bicycle')
                """, app);
        jdbc.update("""
                INSERT INTO travel_companions
                    (id, travel_application_id, sequence_no, companion_type,
                     companion_user_id, companion_name)
                VALUES (?, ?, 2, 'TEXT', NULL, 'Guest'),
                       (?, ?, 1, 'SYSTEM_USER', 4, '市场部员工（演示）')
                """, app + 1, app, app + 2, app);

        queryCounter.reset();
        var aggregate = repository.getDraft(app);

        assertThat(queryCounter.count()).isEqualTo(4);
        assertThat(aggregate.application().remarks()).isEqualTo("travel remarks");
        var draft = (TravelDraft) aggregate.content();
        assertThat(draft.details().transportMode()).isEqualTo(TransportMode.OTHER);
        assertThat(draft.details().transportModeNote()).isEqualTo("Bicycle");
        assertThat(draft.companions()).extracting(TravelCompanion::sequenceNo).containsExactly(1, 2);
        assertThat(draft.companions().getFirst().companionType())
                .isEqualTo(TravelCompanionType.SYSTEM_USER);

        long empty = nextId();
        insertApplication(empty, "TRAVEL", null, null, null, null);
        jdbc.update("""
                INSERT INTO travel_details
                    (application_id, purpose, origin, destination, start_at, end_at,
                     budget_minor, duration_days, transport_mode, transport_mode_note)
                VALUES (?, 'Draft', 'A', 'B', '2026-12-01 00:00:00.000',
                        '2026-12-01 01:00:00.000', 0, 1, NULL, NULL)
                """, empty);
        var emptyDraft = (TravelDraft) repository.getDraft(empty).content();
        assertThat(emptyDraft.details().transportMode()).isNull();
        assertThat(emptyDraft.companions()).isEmpty();
    }

    @Test
    void readsReimbursementExpensesAndReceiptsWithoutExposingStorageKeys() {
        long source = nextId();
        insertApplication(source, "TRAVEL", null, null, null, null, "APPROVED");
        long app = nextId();
        insertApplication(app, "REIMBURSEMENT", null, null, source, 7777L);
        jdbc.update("""
                INSERT INTO reimbursement_details
                    (application_id, source_application_id, explanation,
                     budget_policy_snapshot, over_budget_reason)
                VALUES (?, ?, 'Trip expenses', 'WARN_ONLY', NULL)
                """, app, source);
        jdbc.update("""
                INSERT INTO expense_items
                    (id, reimbursement_id, expense_type, incurred_at, amount_minor,
                     purpose, no_receipt_exception, exception_reason, sequence_no)
                VALUES (?, ?, 'MEALS', '2026-11-20', 2000, 'Dinner', FALSE, NULL, 2),
                       (?, ?, 'TRANSPORT', '2026-11-19', 5777, 'Train', FALSE, NULL, 1)
                """, app + 1, app, app + 2, app);
        insertAttachment(app + 10, "receipt-one");
        insertAttachment(app + 11, "receipt-two");
        jdbc.update("""
                INSERT INTO item_receipts
                    (expense_item_id, attachment_id, reimbursement_id, receipt_no)
                VALUES (?, ?, ?, 'R-001'), (?, ?, ?, NULL)
                """, app + 2, app + 10, app, app + 1, app + 11, app);

        queryCounter.reset();
        var aggregate = repository.getDraft(app);

        assertThat(queryCounter.count()).isEqualTo(5);
        var draft = (ReimbursementDraft) aggregate.content();
        assertThat(draft.details().sourceApplicationId()).isEqualTo(source);
        assertThat(draft.details().budgetPolicySnapshot())
                .isEqualTo(ReimbursementBudgetPolicy.WARN_ONLY);
        assertThat(draft.expenseItems()).extracting(ExpenseItem::amountMinor)
                .containsExactly(5777L, 2000L);
        assertThat(draft.receipts()).hasSize(2);
        assertThat(draft.receipts()).extracting(ReimbursementReceipt::receiptNo)
                .containsExactly("R-001", null);
        assertThat(draft.receipts()).extracting(ReimbursementReceipt::originalName)
                .containsExactlyInAnyOrder("receipt-one.pdf", "receipt-two.pdf");
        assertThat(draft.receipts()).extracting(ReimbursementReceipt::uploaderName)
                .allSatisfy(name -> assertThat(name).isNotBlank());
    }

    @Test
    void readsTheReferencedHistoricalTemplateVersionAndDynamicAttachmentRelations() {
        long template = nextId();
        long versionOne = template + 1;
        long versionTwo = template + 2;
        jdbc.update("""
                INSERT INTO workflow_templates
                    (id, template_key, name, description, status, created_by)
                VALUES (?, ?, 'Equipment loan', 'Historical template', 'PUBLISHED', 1)
                """, template, "TPL-" + template);
        jdbc.update("""
                INSERT INTO workflow_template_versions
                    (id, template_id, version_no, status, department_scope, published_at, created_by)
                VALUES (?, ?, 1, 'DRAFT', 'SELECTED_DEPARTMENTS', NULL, 1),
                       (?, ?, 2, 'DRAFT', 'ALL_DEPARTMENTS', NULL, 1)
                """, versionOne, template, versionTwo, template);
        jdbc.update("""
                INSERT INTO workflow_template_version_departments
                    (template_version_id, department_id, scope_type)
                VALUES (?, 1, 'SELECTED_DEPARTMENTS')
                """, versionOne);
        long textField = template + 10;
        long attachmentField = template + 11;
        long secondAttachmentField = template + 12;
        jdbc.update("""
                INSERT INTO template_fields
                    (id, template_version_id, field_key, label, data_type,
                     required, validation_rule, sequence_no)
                VALUES (?, ?, 'reason', 'Reason', 'TEXT', TRUE, JSON_OBJECT('maxLength', 100), 1),
                       (?, ?, 'documents', 'Documents', 'ATTACHMENT', TRUE, NULL, 2),
                       (?, ?, 'photo', 'Photo', 'ATTACHMENT', FALSE, NULL, 3),
                       (?, ?, 'new_field', 'V2 field', 'TEXT', FALSE, NULL, 1)
                """, textField, versionOne, attachmentField, versionOne,
                secondAttachmentField, versionOne, template + 20, versionTwo);
        jdbc.update("UPDATE workflow_template_versions SET status='PUBLISHED', "
                + "published_at=CURRENT_TIMESTAMP(3) WHERE id IN (?, ?)", versionOne, versionTwo);
        long app = nextId();
        insertApplication(app, "CUSTOM", versionOne, "custom remarks", null, null);
        jdbc.update("""
                INSERT INTO application_field_values
                    (id, application_id, template_version_id, template_field_id, value_text)
                VALUES (?, ?, ?, ?, 'Borrow projector'),
                       (?, ?, ?, ?, NULL),
                       (?, ?, ?, ?, NULL)
                """, app + 1, app, versionOne, textField,
                app + 2, app, versionOne, attachmentField,
                app + 3, app, versionOne, secondAttachmentField);
        for (int index = 0; index < 3; index++) {
            insertAttachment(app + 10 + index, "custom-" + index);
            jdbc.update("""
                    INSERT INTO attachment_binds (application_id, attachment_id, purpose)
                    VALUES (?, ?, 'OTHER')
                    """, app, app + 10 + index);
        }
        jdbc.update("""
                INSERT INTO application_field_attachments
                    (application_id, template_field_id, attachment_id, sequence_no)
                VALUES (?, ?, ?, 2), (?, ?, ?, 1), (?, ?, ?, 1)
                """, app, attachmentField, app + 10,
                app, attachmentField, app + 11,
                app, secondAttachmentField, app + 12);

        queryCounter.reset();
        var aggregate = repository.getDraft(app);

        assertThat(queryCounter.count()).isEqualTo(8);
        assertThat(aggregate.application().templateVersionId()).isEqualTo(versionOne);
        var draft = (CustomApplicationDraft) aggregate.content();
        assertThat(draft.template().description()).isEqualTo("Historical template");
        assertThat(draft.version().versionNo()).isEqualTo(1);
        assertThat(draft.version().departmentScope())
                .isEqualTo(DepartmentScope.SELECTED_DEPARTMENTS);
        assertThat(draft.departments()).singleElement().satisfies(department ->
                assertThat(department.departmentId()).isEqualTo(1));
        assertThat(draft.fields()).extracting(TemplateFieldDefinition::fieldKey)
                .containsExactly("reason", "documents", "photo")
                .doesNotContain("new_field");
        assertThat(draft.fields()).extracting(TemplateFieldDefinition::dataType)
                .contains(TemplateFieldType.ATTACHMENT);
        assertThat(draft.fieldAttachments()).extracting(ApplicationFieldAttachment::attachmentId)
                .containsExactly(app + 11, app + 10, app + 12);
        assertThat(draft.attachments()).hasSize(3);
    }

    @Test
    void rejectsMissingNonDraftAndSemanticallyMismatchedRows() {
        long missing = nextId();
        assertThatThrownBy(() -> repository.getDraft(missing))
                .isInstanceOf(ApplicationDraftNotFoundException.class);

        long submitted = nextId();
        insertApplication(submitted, "TRAVEL", null, null, null, null, "IN_APPROVAL");
        assertThatThrownBy(() -> repository.getDraft(submitted))
                .isInstanceOf(ApplicationIsNotDraftException.class);

        long mismatched = nextId();
        insertApplication(mismatched, "PROCUREMENT", null, null, null, null);
        insertTravelDetails(mismatched);
        assertThatThrownBy(() -> repository.getDraft(mismatched))
                .isInstanceOf(DraftDataIntegrityException.class)
                .hasMessageContaining("business detail tables do not match");

        long multiple = nextId();
        insertApplication(multiple, "PROCUREMENT", null, null, null, null);
        jdbc.update("""
                INSERT INTO procurement_details
                    (application_id, reason, expected_date, budget_minor, single_source, single_source_reason)
                VALUES (?, 'Draft', '2026-12-31', 0, NULL, NULL)
                """, multiple);
        insertTravelDetails(multiple);
        assertThatThrownBy(() -> repository.getDraft(multiple))
                .isInstanceOf(DraftDataIntegrityException.class);
    }

    @Test
    void databaseConstraintsRejectInvalidEnumsAndCrossApplicationDynamicAttachments() {
        long travel = nextId();
        insertApplication(travel, "TRAVEL", null, null, null, null);
        insertTravelDetails(travel);
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE travel_details SET transport_mode = 'SHIP' WHERE application_id = ?", travel))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_travel_transport");

        long template = nextId();
        long version = template + 1;
        long field = template + 2;
        insertCustomTemplate(template, version, field);
        long first = nextId();
        long second = nextId();
        insertApplication(first, "CUSTOM", version, null, null, null);
        insertApplication(second, "CUSTOM", version, null, null, null);
        jdbc.update("""
                INSERT INTO application_field_values
                    (id, application_id, template_version_id, template_field_id, value_text)
                VALUES (?, ?, ?, ?, NULL), (?, ?, ?, ?, NULL)
                """, first + 1, first, version, field, second + 1, second, version, field);
        insertAttachment(first + 10, "first-owner");
        jdbc.update("""
                INSERT INTO attachment_binds (application_id, attachment_id, purpose)
                VALUES (?, ?, 'OTHER')
                """, first, first + 10);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO application_field_attachments
                    (application_id, template_field_id, attachment_id, sequence_no)
                VALUES (?, ?, ?, 1)
                """, second, field, first + 10))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insertApplication(long id, String type, Long templateVersionId,
                                   String remarks, Long sourceApplicationId, Long totalAmountMinor) {
        insertApplication(id, type, templateVersionId, remarks, sourceApplicationId,
                totalAmountMinor, "DRAFT");
    }

    private void insertApplication(long id, String type, Long templateVersionId,
                                   String remarks, Long sourceApplicationId, Long totalAmountMinor,
                                   String status) {
        LocalDateTime submittedAt = "DRAFT".equals(status) ? null : LocalDateTime.now();
        jdbc.update("""
                INSERT INTO applications
                    (id, application_no, application_type, applicant_id, department_id,
                     title, remarks, status, total_amount_minor, template_version_id,
                     source_application_id, submitted_at)
                VALUES (?, ?, ?, 2, 1, 'Draft aggregate', ?, ?, ?, ?, ?, ?)
                """, id, "DRAFT-" + id, type, remarks, status, totalAmountMinor,
                templateVersionId, sourceApplicationId, submittedAt);
    }

    private void insertTravelDetails(long applicationId) {
        jdbc.update("""
                INSERT INTO travel_details
                    (application_id, purpose, origin, destination, start_at, end_at,
                     budget_minor, duration_days, transport_mode, transport_mode_note)
                VALUES (?, 'Draft', 'A', 'B', '2026-12-01 00:00:00.000',
                        '2026-12-01 01:00:00.000', 0, 1, NULL, NULL)
                """, applicationId);
    }

    private void insertAttachment(long id, String name) {
        jdbc.update("""
                INSERT INTO attachments
                    (id, uploader_id, storage_key, original_name, mime_type, size_bytes, sha256)
                VALUES (?, 2, ?, ?, 'application/pdf', 128, ?)
                """, id, "draft/" + id, name + ".pdf", hexHash(id));
    }

    private void insertCustomTemplate(long template, long version, long field) {
        jdbc.update("""
                INSERT INTO workflow_templates
                    (id, template_key, name, status, created_by)
                VALUES (?, ?, 'Attachment template', 'PUBLISHED', 1)
                """, template, "TPL-" + template);
        jdbc.update("""
                INSERT INTO workflow_template_versions
                    (id, template_id, version_no, status, department_scope, published_at, created_by)
                VALUES (?, ?, 1, 'DRAFT', 'ALL_DEPARTMENTS', NULL, 1)
                """, version, template);
        jdbc.update("""
                INSERT INTO template_fields
                    (id, template_version_id, field_key, label, data_type, required, sequence_no)
                VALUES (?, ?, 'attachment', 'Attachment', 'ATTACHMENT', FALSE, 1)
                """, field, version);
        jdbc.update("UPDATE workflow_template_versions SET status='PUBLISHED', "
                + "published_at=CURRENT_TIMESTAMP(3) WHERE id=?", version);
    }

    private static long nextId() {
        return IDS.addAndGet(1_000);
    }

    private static String hexHash(long value) {
        return String.format("%064x", value);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable: " + name);
        }
        return value;
    }

    @TestConfiguration
    static class QueryCounterConfiguration {
        @Bean
        DraftQueryCounter draftQueryCounter() {
            return new DraftQueryCounter();
        }
    }

    @Intercepts(@Signature(type = Executor.class, method = "query",
            args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
    static final class DraftQueryCounter implements Interceptor {
        private final AtomicInteger count = new AtomicInteger();

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            var statement = (MappedStatement) invocation.getArgs()[0];
            if (statement.getId().startsWith(ApplicationDraftMapper.class.getName() + ".")) {
                count.incrementAndGet();
            }
            return invocation.proceed();
        }

        void reset() {
            count.set(0);
        }

        int count() {
            return count.get();
        }
    }
}
