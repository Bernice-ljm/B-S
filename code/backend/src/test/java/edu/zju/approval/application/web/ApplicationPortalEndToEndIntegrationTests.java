package edu.zju.approval.application.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class ApplicationPortalEndToEndIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    private final Map<Long, String> originalPasswordHashes = new LinkedHashMap<>();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @BeforeEach
    void useKnownIsolatedTestPassword() {
        jdbc.queryForList("SELECT id, password_hash FROM users WHERE id IN (2,3,4,6) ORDER BY id")
                .forEach(row -> originalPasswordHashes.put(
                        ((Number) row.get("id")).longValue(), (String) row.get("password_hash")));
        String hash = passwords.encode("stage-2d4-password");
        jdbc.update("UPDATE users SET password_hash=? WHERE id IN (2,3,4,6)", hash);
    }

    @AfterEach
    void restoreOriginalPasswords() {
        originalPasswordHashes.forEach((id, hash) ->
                jdbc.update("UPDATE users SET password_hash=? WHERE id=?", hash, id));
    }

    @Test
    void realSessionCsrfProcurementAndCustomFlowsEnforceAuthorizationAndReachTerminalStates() throws Exception {
        Session applicant = login("employee.rd");
        Session manager = login("manager.rd");
        Session finance = login("finance.approver");
        Session outsider = login("employee.marketing");

        mvc.perform(post("/api/applications/procurement").session(applicant.session)
                        .contentType(MediaType.APPLICATION_JSON).content(procurementJson("missing csrf")))
                .andExpect(status().isForbidden());

        long approvedApplication = createAndSubmitProcurement(applicant, "E2E approved");
        mvc.perform(get("/api/applications/{id}", approvedApplication).session(outsider.session))
                .andExpect(status().isForbidden());

        JsonNode managerPending = body(mvc.perform(get("/api/workflow/tasks/pending").session(manager.session))
                .andExpect(status().isOk()).andReturn());
        long managerTask = taskFor(managerPending, approvedApplication);
        mvc.perform(get("/api/applications/{id}", approvedApplication).session(manager.session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.progress[0].status").value("PENDING"));
        act(manager, managerTask, "APPROVE", "department accepted");

        long financeTask = taskFor(body(mvc.perform(get("/api/workflow/tasks/pending").session(finance.session))
                .andExpect(status().isOk()).andReturn()), approvedApplication);
        mvc.perform(post("/api/workflow/tasks/{id}/actions", financeTask).session(outsider.session)
                        .cookie(outsider.csrfCookie)
                        .header(outsider.csrfHeader, outsider.csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(actionJson("APPROVE", "not mine")))
                .andExpect(status().isForbidden());
        act(finance, financeTask, "APPROVE", "finance accepted");
        mvc.perform(get("/api/applications/{id}", approvedApplication).session(applicant.session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.history.length()").value(3));

        long rejectedApplication = createAndSubmitProcurement(applicant, "E2E rejected");
        long rejectTask = taskFor(body(mvc.perform(get("/api/workflow/tasks/pending").session(manager.session))
                .andExpect(status().isOk()).andReturn()), rejectedApplication);
        act(manager, rejectTask, "REJECT", "insufficient justification");
        mvc.perform(get("/api/applications/{id}", rejectedApplication).session(applicant.session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.progress[1].status").value("CANCELLED"));

        long templateVersion = createPublishedTemplateFixture();
        long customApplication = createAndSubmitCustom(applicant, templateVersion);
        long customManagerTask = taskFor(body(mvc.perform(get("/api/workflow/tasks/pending").session(manager.session))
                .andExpect(status().isOk()).andReturn()), customApplication);
        act(manager, customManagerTask, "APPROVE", "manager accepted template request");
        long customDirectTask = taskFor(body(mvc.perform(get("/api/workflow/tasks/pending").session(finance.session))
                .andExpect(status().isOk()).andReturn()), customApplication);
        act(finance, customDirectTask, "APPROVE", "direct user accepted");
        mvc.perform(get("/api/applications/{id}", customApplication).session(applicant.session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.progress.length()").value(2))
                .andExpect(jsonPath("$.customFields['用途']").value("培训申请"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_instances WHERE application_id IN (?,?,?)",
                Integer.class, approvedApplication, rejectedApplication, customApplication)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE application_id IN (?,?,?)",
                Integer.class, approvedApplication, rejectedApplication, customApplication)).isEqualTo(8);
    }

    private long createAndSubmitProcurement(Session session, String title) throws Exception {
        JsonNode created = body(postCreatedJson("/api/applications/procurement", session, procurementJson(title)));
        long id = created.get("id").asLong();
        postJson("/api/applications/" + id + "/submit", session,
                "{\"expectedDraftVersion\":0,\"idempotencyKey\":\"" + UUID.randomUUID() + "\"}");
        return id;
    }

    private long createAndSubmitCustom(Session session, long version) throws Exception {
        long fieldId = jdbc.queryForObject("SELECT id FROM template_fields WHERE template_version_id=?",
                Long.class, version);
        String request = "{\"title\":\"E2E custom\",\"templateVersionId\":" + version
                + ",\"totalAmountMinor\":0,\"fields\":[{\"fieldId\":" + fieldId
                + ",\"value\":\"培训申请\"}]}";
        JsonNode created = body(postCreatedJson("/api/applications/custom", session, request));
        long id = created.get("id").asLong();
        postJson("/api/applications/" + id + "/submit", session,
                "{\"expectedDraftVersion\":0,\"idempotencyKey\":\"" + UUID.randomUUID() + "\"}");
        return id;
    }

    private long createPublishedTemplateFixture() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO workflow_templates (template_key,name,status,created_by,description) "
                + "VALUES (?,?,'PUBLISHED',1,'2D4 E2E fixture')", "E2E_" + suffix, "E2E template " + suffix);
        long template = jdbc.queryForObject("SELECT id FROM workflow_templates WHERE template_key=?", Long.class,
                "E2E_" + suffix);
        jdbc.update("INSERT INTO workflow_template_versions "
                + "(template_id,version_no,status,department_scope,published_at,created_by) "
                + "VALUES (?,1,'DRAFT','ALL_DEPARTMENTS',NULL,1)", template);
        long version = jdbc.queryForObject("SELECT id FROM workflow_template_versions WHERE template_id=?", Long.class,
                template);
        jdbc.update("INSERT INTO template_fields "
                + "(template_version_id,field_key,label,data_type,required,sequence_no) VALUES (?,'purpose','用途','TEXT',TRUE,1)", version);
        jdbc.update("INSERT INTO template_nodes (template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) "
                + "VALUES (?,1,'部门负责人审批','SINGLE','DEPARTMENT_MANAGER',CAST(? AS JSON))", version,
                "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}");
        jdbc.update("INSERT INTO template_nodes (template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) "
                + "VALUES (?,2,'指定审批人审批','SINGLE','DIRECT_USER',CAST(? AS JSON))", version,
                "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":6}");
        jdbc.update("UPDATE workflow_template_versions SET status='PUBLISHED', "
                + "published_at=CURRENT_TIMESTAMP(3) WHERE id=?", version);
        return version;
    }

    private Session login(String username) throws Exception {
        var initialSession = new org.springframework.mock.web.MockHttpSession();
        MvcResult csrf = mvc.perform(get("/api/auth/csrf").session(initialSession))
                .andExpect(status().isOk()).andReturn();
        JsonNode token = body(csrf);
        var csrfCookie = csrf.getResponse().getCookie("XSRF-TOKEN");
        assertThat(csrfCookie).isNotNull();
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .session(initialSession)
                        .cookie(csrfCookie)
                        .header(token.get("headerName").asText(), csrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"stage-2d4-password\"}"))
                .andExpect(status().isOk()).andReturn();
        var session = (org.springframework.mock.web.MockHttpSession) result.getRequest().getSession(false);
        MvcResult rotated = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        JsonNode next = body(rotated);
        var rotatedCookie = rotated.getResponse().getCookie("XSRF-TOKEN");
        assertThat(rotatedCookie).isNotNull();
        return new Session(session, next.get("headerName").asText(), rotatedCookie.getValue(), rotatedCookie);
    }

    private MvcResult postJson(String path, Session session, String content) throws Exception {
        return postJson(path, session, content, HttpStatus.OK);
    }

    private MvcResult postCreatedJson(String path, Session session, String content) throws Exception {
        return postJson(path, session, content, HttpStatus.CREATED);
    }

    private MvcResult postJson(String path, Session session, String content, HttpStatus expectedStatus)
            throws Exception {
        return mvc.perform(post(path).session(session.session).cookie(session.csrfCookie)
                        .header(session.csrfHeader, session.csrfToken)
                        .contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().is(expectedStatus.value())).andReturn();
    }

    private void act(Session session, long taskId, String action, String comment) throws Exception {
        postJson("/api/workflow/tasks/" + taskId + "/actions", session, actionJson(action, comment));
    }

    private String actionJson(String action, String comment) {
        return "{\"action\":\"" + action + "\",\"comment\":\"" + comment
                + "\",\"idempotencyKey\":\"" + UUID.randomUUID() + "\"}";
    }

    private String procurementJson(String title) {
        String date = LocalDate.now().plusDays(10).toString();
        return "{\"title\":\"" + title + "\",\"reason\":\"course equipment\",\"expectedDate\":\""
                + date + "\",\"budgetMinor\":50000,\"singleSource\":false,\"items\":["
                + "{\"itemName\":\"Keyboard\",\"quantity\":1,\"unit\":\"piece\",\"unitPriceMinor\":12000},"
                + "{\"itemName\":\"Display\",\"quantity\":1,\"unit\":\"piece\",\"unitPriceMinor\":28000}],"
                + "\"quotes\":[{\"supplierName\":\"Supplier A\",\"quoteTotalMinor\":40000,\"quotedAt\":\""
                + date + "\",\"selected\":true,\"selectionReason\":\"lowest\",\"purchaseUrl\":\"https://example.test/a\"},"
                + "{\"supplierName\":\"Supplier B\",\"quoteTotalMinor\":42000,\"quotedAt\":\"" + date
                + "\",\"selected\":false,\"purchaseUrl\":\"https://example.test/b\"}]}";
    }

    private long taskFor(JsonNode page, long applicationId) {
        for (JsonNode item : page.get("items")) if (item.get("applicationId").asLong() == applicationId)
            return item.get("taskId").asLong();
        throw new AssertionError("pending task not found for application " + applicationId);
    }
    private JsonNode body(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsByteArray()); }
    private static String required(String name) { String value=System.getenv(name); if(value==null||value.isBlank()) throw new IllegalStateException(name+" is required"); return value; }
    private record Session(
            org.springframework.mock.web.MockHttpSession session,
            String csrfHeader,
            String csrfToken,
            jakarta.servlet.http.Cookie csrfCookie) { }
}
