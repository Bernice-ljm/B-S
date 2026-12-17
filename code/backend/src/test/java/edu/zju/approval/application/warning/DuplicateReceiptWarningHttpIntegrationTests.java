package edu.zju.approval.application.warning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class DuplicateReceiptWarningHttpIntegrationTests {
    private static final String PASSWORD = "duplicate-warning-http-password";

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder passwordEncoder;

    private final Map<Long, String> originalPasswordHashes = new LinkedHashMap<>();
    private final List<Long> applicationIds = new ArrayList<>();
    private final List<Long> attachmentIds = new ArrayList<>();
    private long currentApplicationId;
    private long candidateApplicationId;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("app.storage.attachment-root", () -> Path.of(
                System.getProperty("java.io.tmpdir"), "bs-duplicate-receipt-warning-http-tests").toString());
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @BeforeEach
    void fixture() {
        jdbc.queryForList("SELECT id,password_hash FROM users WHERE id IN (2,4) ORDER BY id")
                .forEach(row -> originalPasswordHashes.put(((Number) row.get("id")).longValue(),
                        (String) row.get("password_hash")));
        jdbc.update("UPDATE users SET password_hash=? WHERE id IN (2,4)", passwordEncoder.encode(PASSWORD));

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String receiptNo = "HTTP-" + suffix;
        String hash = "9".repeat(64);
        currentApplicationId = insertReimbursement("HTC-" + suffix, 2, 1, "DRAFT", null,
                receiptNo, hash);
        candidateApplicationId = insertReimbursement("HTA-" + suffix, 4, 2, "APPROVED",
                LocalDateTime.of(2026, 12, 17, 11, 0), receiptNo, hash);
    }

    @AfterEach
    void cleanup() {
        if (!applicationIds.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(applicationIds.size(), "?"));
            Object[] ids = applicationIds.toArray();
            jdbc.update("DELETE FROM item_receipts WHERE reimbursement_id IN (" + placeholders + ")", ids);
            jdbc.update("DELETE FROM expense_items WHERE reimbursement_id IN (" + placeholders + ")", ids);
            jdbc.update("DELETE FROM reimbursement_details WHERE application_id IN (" + placeholders + ")", ids);
            jdbc.update("DELETE FROM applications WHERE id IN (" + placeholders + ")", ids);
        }
        if (!attachmentIds.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(attachmentIds.size(), "?"));
            jdbc.update("DELETE FROM attachments WHERE id IN (" + placeholders + ")", attachmentIds.toArray());
        }
        originalPasswordHashes.forEach((id, hash) ->
                jdbc.update("UPDATE users SET password_hash=? WHERE id=?", hash, id));
    }

    @Test
    void realHttpSessionCsrfAndDetailAuthorizationKeepCandidateDataMinimized() throws Exception {
        HttpClient anonymous = HttpClient.newHttpClient();
        HttpResponse<String> unauthenticated = get(anonymous,
                "/api/applications/" + currentApplicationId);
        assertThat(unauthenticated.statusCode()).isIn(401, 403);

        HttpClient applicant = login("employee.rd");
        HttpResponse<String> response = get(applicant,
                "/api/applications/" + currentApplicationId);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = json.readTree(response.body());
        JsonNode check = body.path("reimbursement").path("duplicateReceiptCheck");
        assertThat(check.path("available").asBoolean()).isTrue();
        assertThat(check.path("warnings")).hasSize(1);
        JsonNode warning = check.path("warnings").get(0);
        assertThat(json.convertValue(warning.path("matchReasons"), List.class))
                .containsExactly("RECEIPT_NO_MATCH", "FILE_HASH_MATCH");
        assertThat(warning.path("candidateApplicationCount").asInt()).isEqualTo(1);
        JsonNode candidate = warning.path("candidates").get(0);
        assertThat(candidate.path("status").asText()).isEqualTo("APPROVED");
        assertThat(candidate.has("applicationId")).isFalse();
        assertThat(candidate.has("attachmentId")).isFalse();
        assertThat(candidate.has("applicantName")).isFalse();
        assertThat(candidate.has("departmentName")).isFalse();
        assertThat(candidate.has("downloadUrl")).isFalse();
        assertThat(response.body()).doesNotContain("HTA-");

        HttpResponse<String> forged = get(applicant,
                "/api/applications/" + currentApplicationId
                        + "?departmentId=2&receiptNo=FORGED&candidateApplicationId=" + candidateApplicationId);
        assertThat(forged.statusCode()).isEqualTo(200);
        assertThat(json.readTree(forged.body()).path("reimbursement").path("duplicateReceiptCheck"))
                .isEqualTo(check);

        HttpClient outsider = login("employee.marketing");
        assertThat(get(outsider, "/api/applications/" + currentApplicationId).statusCode()).isEqualTo(403);

        HttpRequest noCsrfSubmit = HttpRequest.newBuilder(uri(
                        "/api/applications/" + currentApplicationId + "/submit"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"expectedDraftVersion\":0,\"idempotencyKey\":\"" + UUID.randomUUID() + "\"}"))
                .build();
        assertThat(applicant.send(noCsrfSubmit, HttpResponse.BodyHandlers.ofString()).statusCode())
                .isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id=?", String.class,
                currentApplicationId)).isEqualTo("DRAFT");
    }

    private HttpClient login(String username) throws Exception {
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
        HttpResponse<String> csrf = get(client, "/api/auth/csrf");
        assertThat(csrf.statusCode()).isEqualTo(200);
        String token = cookies.getCookieStore().get(uri("/api/auth/csrf")).stream()
                .filter(cookie -> "XSRF-TOKEN".equals(cookie.getName()))
                .map(cookie -> URLDecoder.decode(cookie.getValue(), StandardCharsets.UTF_8))
                .findFirst().orElseThrow();
        HttpRequest login = HttpRequest.newBuilder(uri("/api/auth/login"))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build();
        assertThat(client.send(login, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        return client;
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private long insertReimbursement(String applicationNo, long applicantId, long departmentId,
                                     String status, LocalDateTime submittedAt,
                                     String receiptNo, String hash) {
        jdbc.update("INSERT INTO applications (application_no,application_type,applicant_id,department_id,title," +
                        "status,total_amount_minor,submitted_at) VALUES (?,'REIMBURSEMENT',?,?,?, ?,100,?)",
                applicationNo, applicantId, departmentId, "HTTP duplicate warning " + applicationNo,
                status, submittedAt);
        long applicationId = jdbc.queryForObject("SELECT id FROM applications WHERE application_no=?",
                Long.class, applicationNo);
        applicationIds.add(applicationId);
        jdbc.update("INSERT INTO reimbursement_details " +
                        "(application_id,source_application_id,explanation,budget_policy_snapshot) " +
                        "VALUES (?,NULL,'fixture','WARN_ONLY')", applicationId);
        jdbc.update("INSERT INTO expense_items " +
                        "(reimbursement_id,expense_type,incurred_at,amount_minor,purpose," +
                        "no_receipt_exception,exception_reason,sequence_no) " +
                        "VALUES (?,'OTHER',?,100,'fixture',FALSE,NULL,1)",
                applicationId, LocalDate.of(2026, 12, 16));
        long expenseId = jdbc.queryForObject(
                "SELECT id FROM expense_items WHERE reimbursement_id=? AND sequence_no=1",
                Long.class, applicationId);
        String storageKey = "duplicate-warning-http/" + applicationNo + ".pdf";
        jdbc.update("INSERT INTO attachments " +
                        "(uploader_id,storage_key,original_name,mime_type,size_bytes,sha256) " +
                        "VALUES (?,?,?,'application/pdf',100,?)",
                applicantId, storageKey, applicationNo + ".pdf", hash);
        long attachmentId = jdbc.queryForObject("SELECT id FROM attachments WHERE storage_key=?",
                Long.class, storageKey);
        attachmentIds.add(attachmentId);
        jdbc.update("INSERT INTO item_receipts " +
                        "(expense_item_id,attachment_id,reimbursement_id,receipt_no) VALUES (?,?,?,?)",
                expenseId, attachmentId, applicationId, receiptNo);
        return applicationId;
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
