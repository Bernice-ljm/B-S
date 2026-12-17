package edu.zju.approval.attachment;

import edu.zju.approval.auth.AuthenticatedUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class AttachmentBindingMySqlIntegrationTests {
    private static final String RUN = UUID.randomUUID().toString().replace("-", "");
    private static final String APPLICATION_NUMBER_SUFFIX = RUN.substring(0, 12);
    private static final long APPLICATION_ONE = 91_001L;
    private static final long APPLICATION_TWO = 91_002L;
    private static final long ATTACHMENT_ONE = 92_001L;
    private static final long ATTACHMENT_TWO = 92_002L;
    private static final long ATTACHMENT_THREE = 92_003L;
    private static final long TEMPLATE = 93_001L;
    private static final long TEMPLATE_VERSION = 93_002L;
    private static final long TEMPLATE_FIELD = 93_003L;

    @Autowired private AttachmentService service;
    @Autowired private JdbcTemplate jdbc;

    private AuthenticatedUser actor;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
        registry.add("app.storage.attachment-root", () -> Path.of(
                System.getProperty("java.io.tmpdir"), "bs-6a5a-attachment-binding-" + RUN).toString());
    }

    @BeforeEach
    void createFixtures() {
        actor = new AuthenticatedUser(2L, "employee.rd",
                jdbc.queryForObject("SELECT full_name FROM users WHERE id=2", String.class),
                1L, Set.of("EMPLOYEE"), "ACTIVE");
        insertApplication(APPLICATION_ONE, "ATT-ONE-" + APPLICATION_NUMBER_SUFFIX, "PROCUREMENT", null);
        insertApplication(APPLICATION_TWO, "ATT-TWO-" + APPLICATION_NUMBER_SUFFIX, "PROCUREMENT", null);
        insertAttachment(ATTACHMENT_ONE, "one-" + RUN);
        insertAttachment(ATTACHMENT_TWO, "two-" + RUN);
        insertAttachment(ATTACHMENT_THREE, "three-" + RUN);
    }

    @AfterEach
    void removeFixtures() {
        jdbc.update("DELETE FROM applications WHERE id IN (?, ?)", APPLICATION_ONE, APPLICATION_TWO);
        jdbc.update("DELETE FROM attachments WHERE id IN (?, ?, ?)",
                ATTACHMENT_ONE, ATTACHMENT_TWO, ATTACHMENT_THREE);
        jdbc.update("DELETE FROM template_fields WHERE id=?", TEMPLATE_FIELD);
        jdbc.update("DELETE FROM workflow_template_versions WHERE id=?", TEMPLATE_VERSION);
        jdbc.update("DELETE FROM workflow_templates WHERE id=?", TEMPLATE);
    }

    @Test
    void repeatedIdenticalBindIsIdempotentAndLegalMultipleAttachmentsRemainIndependent() {
        var request = applicationBinding(ATTACHMENT_ONE);

        AttachmentView first = service.bind(actor, APPLICATION_ONE, request);
        AttachmentView replay = service.bind(actor, APPLICATION_ONE, request);
        service.bind(actor, APPLICATION_ONE, applicationBinding(ATTACHMENT_TWO));

        assertThat(replay).isEqualTo(first);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM attachment_binds WHERE application_id=?",
                Integer.class, APPLICATION_ONE)).isEqualTo(2);
        assertThat(jdbc.queryForList(
                "SELECT attachment_id FROM attachment_binds WHERE application_id=? ORDER BY attachment_id",
                Long.class, APPLICATION_ONE)).containsExactly(ATTACHMENT_ONE, ATTACHMENT_TWO);
    }

    @Test
    void concurrentCrossApplicationBindHasOneWinnerAndNoPartialSecondRelationship() throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var done = new CountDownLatch(2);
        var successes = new AtomicInteger();
        var rejected = new AtomicInteger();
        var unexpected = new AtomicReference<Throwable>();

        Thread first = Thread.ofVirtual().start(() -> bindAfterStart(
                APPLICATION_ONE, ready, start, done, successes, rejected, unexpected));
        Thread second = Thread.ofVirtual().start(() -> bindAfterStart(
                APPLICATION_TWO, ready, start, done, successes, rejected, unexpected));
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(15, TimeUnit.SECONDS)).isTrue();
        first.join(1000);
        second.join(1000);

        assertThat(unexpected.get()).isNull();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM attachment_binds WHERE attachment_id=?",
                Integer.class, ATTACHMENT_ONE)).isEqualTo(1);
    }

    @Test
    void fieldRelationFailureRollsBackTheBaseBinding() {
        replaceFirstApplicationWithCustomFixture();
        service.bindField(actor, APPLICATION_ONE, TEMPLATE_FIELD, ATTACHMENT_ONE, 1);

        assertThatThrownBy(() -> service.bindField(
                actor, APPLICATION_ONE, TEMPLATE_FIELD, ATTACHMENT_TWO, 1))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM attachment_binds WHERE application_id=? AND attachment_id=?",
                Integer.class, APPLICATION_ONE, ATTACHMENT_TWO)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM application_field_attachments WHERE application_id=?",
                Integer.class, APPLICATION_ONE)).isEqualTo(1);
    }

    private void bindAfterStart(long applicationId, CountDownLatch ready, CountDownLatch start,
                                CountDownLatch done, AtomicInteger successes, AtomicInteger rejected,
                                AtomicReference<Throwable> unexpected) {
        ready.countDown();
        try {
            start.await(5, TimeUnit.SECONDS);
            service.bind(actor, applicationId, applicationBinding(ATTACHMENT_ONE));
            successes.incrementAndGet();
        } catch (AttachmentException ex) {
            if (ex.reason() == AttachmentException.Reason.ALREADY_BOUND) rejected.incrementAndGet();
            else unexpected.compareAndSet(null, ex);
        } catch (Throwable ex) {
            unexpected.compareAndSet(null, ex);
        } finally {
            done.countDown();
        }
    }

    private void replaceFirstApplicationWithCustomFixture() {
        jdbc.update("DELETE FROM applications WHERE id=?", APPLICATION_ONE);
        jdbc.update("INSERT INTO workflow_templates (id, template_key, name, status, created_by) "
                + "VALUES (?, ?, 'Attachment test', 'DRAFT', 1)", TEMPLATE, "ATT-TPL-" + RUN);
        jdbc.update("INSERT INTO workflow_template_versions "
                + "(id, template_id, version_no, status, published_at, created_by, department_scope) "
                + "VALUES (?, ?, 1, 'DRAFT', NULL, 1, 'ALL_DEPARTMENTS')", TEMPLATE_VERSION, TEMPLATE);
        jdbc.update("INSERT INTO template_fields "
                + "(id, template_version_id, field_key, label, data_type, required, sequence_no) "
                + "VALUES (?, ?, 'evidence', 'Evidence', 'ATTACHMENT', FALSE, 1)",
                TEMPLATE_FIELD, TEMPLATE_VERSION);
        insertApplication(APPLICATION_ONE, "ATT-CUSTOM-" + APPLICATION_NUMBER_SUFFIX, "CUSTOM", TEMPLATE_VERSION);
        jdbc.update("INSERT INTO application_field_values "
                + "(application_id, template_version_id, template_field_id, value_text) "
                + "VALUES (?, ?, ?, NULL)", APPLICATION_ONE, TEMPLATE_VERSION, TEMPLATE_FIELD);
    }

    private void insertApplication(long id, String number, String type, Long templateVersionId) {
        jdbc.update("INSERT INTO applications "
                        + "(id, application_no, application_type, applicant_id, department_id, title, "
                        + "status, total_amount_minor, template_version_id) "
                        + "VALUES (?, ?, ?, 2, 1, 'Attachment binding test', 'DRAFT', 0, ?)",
                id, number, type, templateVersionId);
    }

    private void insertAttachment(long id, String storageKey) {
        jdbc.update("INSERT INTO attachments "
                        + "(id, uploader_id, storage_key, original_name, mime_type, size_bytes, sha256) "
                        + "VALUES (?, 2, ?, 'evidence.pdf', 'application/pdf', 10, ?)",
                id, storageKey, String.format("%064d", id));
    }

    private static AttachmentBindingRequest applicationBinding(long attachmentId) {
        return new AttachmentBindingRequest(
                attachmentId, AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
