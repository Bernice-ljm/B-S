package edu.zju.approval.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import jakarta.servlet.http.Cookie;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.transaction.TransactionalTestExecutionListener;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
@TestExecutionListeners(
        listeners = {DependencyInjectionTestExecutionListener.class, TransactionalTestExecutionListener.class},
        mergeMode = TestExecutionListeners.MergeMode.REPLACE_DEFAULTS)
@Transactional
class AuthenticationIntegrationTests {

    private static final String PASSWORD = "Stage2A2-Test-Password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> requiredEnvironment("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> requiredEnvironment("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> requiredEnvironment("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
        registry.add("app.persistence.enabled", () -> true);
    }

    @BeforeEach
    void createAuthenticationUsers() {
        insertUser("auth.employee", "Auth Employee", "auth.employee@example.test", "ACTIVE", 1L);
        insertUser("auth.admin", "Auth Admin", "auth.admin@example.test", "ACTIVE", 1L);
        insertUser("auth.disabled", "Auth Disabled", "auth.disabled@example.test", "DISABLED", 1L);
        insertUser("auth.pending", "Auth Pending", "auth.pending@example.test", "PENDING_CONFIRMATION", null);
        grantRole("auth.employee", 1L);
        grantRole("auth.admin", 1L);
        grantRole("auth.admin", 5L);
    }

    @Test
    void loginLoadsDatabaseUserRolesAndCreatesSession() throws Exception {
        var originalSession = new MockHttpSession();
        String oldSessionId = originalSession.getId();
        CsrfExchange csrf = obtainCsrf(originalSession);

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .session(originalSession)
                        .cookie(csrf.cookie())
                        .header("X-XSRF-TOKEN", csrf.cookie().getValue())
                        .contentType("application/json")
                        .content(loginJson("auth.admin", PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("auth.admin"))
                .andExpect(jsonPath("$.roleKeys[0]").exists())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNotNull();
        assertThat(result.getRequest().getSession(false).getId()).isNotEqualTo(oldSessionId);
        assertThat(result.getResponse().getContentAsString()).contains("EMPLOYEE", "SYSTEM_ADMIN");
    }

    @Test
    void rejectsWrongPasswordUnknownAndDisabledUsersUniformly() throws Exception {
        assertLoginRejected("auth.employee", "wrong-password");
        assertLoginRejected("auth.missing", PASSWORD);
        assertLoginRejected("auth.disabled", PASSWORD);
    }

    @Test
    void pendingUserGetsRestrictedSessionAndStatusTransitionInvalidatesIt() throws Exception {
        MockHttpSession session=login("auth.pending");
        mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_CONFIRMATION"))
                .andExpect(jsonPath("$.department").isEmpty()).andExpect(jsonPath("$.roleKeys").isEmpty());
        mockMvc.perform(get("/api/applications").session(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_PENDING_CONFIRMATION"));
        mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk());
        jdbcTemplate.update("UPDATE users SET status='ACTIVE', department_id=1 WHERE username='auth.pending'");
        mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void registrationPersistsPendingIdentityAndDepartmentJoinWithoutSession() throws Exception {
        var session=new MockHttpSession();var csrf=obtainCsrf(session);
        String body=objectMapper.writeValueAsString(Map.of("username","  Fresh.User ","fullName"," 新员工 ","email"," FRESH@EXAMPLE.TEST ","password","Register-Password-1","requestedDepartmentId",1));
        MvcResult result=mockMvc.perform(post("/api/auth/register").session(session).cookie(csrf.cookie())
                        .header("X-XSRF-TOKEN",csrf.cookie().getValue()).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("fresh.user"))
                .andExpect(jsonPath("$.status").value("PENDING_CONFIRMATION"))
                .andExpect(jsonPath("$.department").isEmpty()).andExpect(jsonPath("$.roleKeys").isEmpty())
                .andExpect(jsonPath("$.membershipRequest.requestType").value("DEPARTMENT_JOIN"))
                .andExpect(jsonPath("$.membershipRequest.status").value("PENDING")).andReturn();
        assertThat(result.getRequest().getSession(false).getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
        var row=jdbcTemplate.queryForMap("SELECT department_id,status,password_hash,email FROM users WHERE username='fresh.user'");
        assertThat(row.get("department_id")).isNull();assertThat(row.get("status")).isEqualTo("PENDING_CONFIRMATION");
        assertThat(row.get("email")).isEqualTo("fresh@example.test");assertThat(encoderMatches(row.get("password_hash"))).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM user_roles ur JOIN users u ON u.id=ur.user_id WHERE u.username='fresh.user'",Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM membership_requests mr JOIN users u ON u.id=mr.user_id WHERE u.username='fresh.user' AND mr.request_type='DEPARTMENT_JOIN' AND mr.status='PENDING'",Integer.class)).isEqualTo(1);
    }

    @Test
    void registrationAndProfileRejectUnknownPrivilegeFields() throws Exception {
        var anonymous=new MockHttpSession();var csrf=obtainCsrf(anonymous);
        mockMvc.perform(post("/api/auth/register").session(anonymous).cookie(csrf.cookie()).header("X-XSRF-TOKEN",csrf.cookie().getValue())
                        .contentType("application/json").content(objectMapper.writeValueAsString(Map.of("username","attacker","fullName","A","email","a@example.test","password","Password-123","requestedDepartmentId",1,"status","ACTIVE","role","SYSTEM_ADMIN"))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        var session=login("auth.employee");var authCsrf=obtainCsrf(session);
        mockMvc.perform(patch("/api/auth/me").session(session).cookie(authCsrf.cookie()).header("X-XSRF-TOKEN",authCsrf.cookie().getValue())
                        .contentType("application/json").content(objectMapper.writeValueAsString(Map.of("fullName","Changed","status","DISABLED"))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void pendingUserCanUpdateOnlyOwnProfile() throws Exception {
        var session=login("auth.pending");var csrf=obtainCsrf(session);
        mockMvc.perform(patch("/api/auth/me").session(session).cookie(csrf.cookie()).header("X-XSRF-TOKEN",csrf.cookie().getValue())
                        .contentType("application/json").content(objectMapper.writeValueAsString(Map.of("fullName"," Pending Renamed ","email"," PENDING.NEW@EXAMPLE.TEST "))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Pending Renamed"))
                .andExpect(jsonPath("$.email").value("pending.new@example.test"));
        assertThat(jdbcTemplate.queryForMap("SELECT status,department_id FROM users WHERE username='auth.pending'").get("status")).isEqualTo("PENDING_CONFIRMATION");
    }

    @Test
    void profileEmailConflictRollsBackNameAndUnavailableDepartmentIsRejected() throws Exception {
        var session=login("auth.employee");var csrf=obtainCsrf(session);
        mockMvc.perform(patch("/api/auth/me").session(session).cookie(csrf.cookie()).header("X-XSRF-TOKEN",csrf.cookie().getValue())
                        .contentType("application/json").content(objectMapper.writeValueAsString(Map.of("fullName","Must Roll Back","email","auth.admin@example.test"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDENTITY_ALREADY_EXISTS"));
        assertThat(jdbcTemplate.queryForObject("SELECT full_name FROM users WHERE username='auth.employee'",String.class)).isEqualTo("Auth Employee");
        var anonymous=new MockHttpSession();var anonymousCsrf=obtainCsrf(anonymous);
        mockMvc.perform(post("/api/auth/register").session(anonymous).cookie(anonymousCsrf.cookie()).header("X-XSRF-TOKEN",anonymousCsrf.cookie().getValue())
                        .contentType("application/json").content(objectMapper.writeValueAsString(Map.of("username","bad.department","fullName","Bad Department","email","bad.department@example.test","password","Password-123","requestedDepartmentId",999999))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REQUESTED_DEPARTMENT_UNAVAILABLE"));
    }

    private boolean encoderMatches(Object hash){return passwordEncoder.matches("Register-Password-1",String.valueOf(hash));}

    @Test
    void currentUserRequiresAuthenticationAndKeepsUsersIsolated() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        MockHttpSession employeeSession = login("auth.employee");
        MockHttpSession adminSession = login("auth.admin");

        mockMvc.perform(get("/api/auth/me").session(employeeSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("auth.employee"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("SYSTEM_ADMIN"))));
        mockMvc.perform(get("/api/auth/me").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("auth.admin"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("SYSTEM_ADMIN")));
        mockMvc.perform(get("/api/applications").session(employeeSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mockMvc.perform(get("/api/notifications").session(employeeSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mockMvc.perform(get("/api/notifications"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutInvalidatesSessionAndRepeatedLogoutDoesNotFailWithServerError() throws Exception {
        MockHttpSession session = login("auth.employee");
        CsrfExchange authenticatedCsrf = obtainCsrf(session);

        MvcResult logout = mockMvc.perform(post("/api/auth/logout")
                        .session(session)
                        .cookie(authenticatedCsrf.cookie())
                        .header("X-XSRF-TOKEN", authenticatedCsrf.cookie().getValue()))
                .andExpect(status().isNoContent())
                .andReturn();
        assertDeletedCookie(logout, "JSESSIONID");
        assertDeletedCookie(logout, "XSRF-TOKEN");
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());

        CsrfExchange anonymousCsrf = obtainCsrf(new MockHttpSession());
        mockMvc.perform(post("/api/auth/logout")
                        .session(anonymousCsrf.session())
                        .cookie(anonymousCsrf.cookie())
                        .header("X-XSRF-TOKEN", anonymousCsrf.cookie().getValue()))
                .andExpect(status().isNoContent());
    }

    @Test
    void csrfProtectsStateChangesButNotSafeReads() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .content(loginJson("auth.employee", PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        var session = new MockHttpSession();
        CsrfExchange anonymousCsrf = obtainCsrf(session);
        assertThat(anonymousCsrf.cookie().isHttpOnly()).isFalse();
        assertThat(anonymousCsrf.cookie().getSecure()).isFalse();
        assertThat(anonymousCsrf.cookie().getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(anonymousCsrf.responseToken()).isNotEqualTo(anonymousCsrf.cookie().getValue());

        mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .cookie(anonymousCsrf.cookie())
                        .contentType("application/json")
                        .content(loginJson("auth.employee", PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .header("X-XSRF-TOKEN", anonymousCsrf.cookie().getValue())
                        .contentType("application/json")
                        .content(loginJson("auth.employee", PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .cookie(anonymousCsrf.cookie())
                        .header("X-XSRF-TOKEN", "wrong-token")
                        .contentType("application/json")
                        .content(loginJson("auth.employee", PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        MvcResult login = performLogin("auth.employee", session, anonymousCsrf.cookie());
        assertDeletedCookie(login, "XSRF-TOKEN");
        CsrfExchange authenticatedCsrf = obtainCsrf(session);
        assertThat(authenticatedCsrf.cookie().getValue())
                .isNotEqualTo(anonymousCsrf.cookie().getValue());

        mockMvc.perform(post("/api/auth/logout")
                        .session(session)
                        .cookie(authenticatedCsrf.cookie())
                        .header("X-XSRF-TOKEN", anonymousCsrf.cookie().getValue()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/logout")
                        .session(session)
                        .cookie(authenticatedCsrf.cookie())
                        .header("X-XSRF-TOKEN", authenticatedCsrf.cookie().getValue()))
                .andExpect(status().isNoContent());

        CsrfExchange afterLogout = obtainCsrf(new MockHttpSession());
        performLogin("auth.employee", afterLogout.session(), afterLogout.cookie());
    }

    @Test
    void authenticatedSessionIsRejectedAfterAccountIsDisabled() throws Exception {
        MockHttpSession session = login("auth.employee");
        jdbcTemplate.update("UPDATE users SET status = 'DISABLED' WHERE username = ?", "auth.employee");

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        jdbcTemplate.update("UPDATE users SET status = 'ACTIVE' WHERE username = ?", "auth.employee");
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());
        login("auth.employee");
    }

    private MockHttpSession login(String username) throws Exception {
        var session = new MockHttpSession();
        CsrfExchange csrf = obtainCsrf(session);
        MvcResult result = performLogin(username, session, csrf.cookie());
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private void assertLoginRejected(String username, String password) throws Exception {
        var session = new MockHttpSession();
        CsrfExchange csrf = obtainCsrf(session);
        mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .cookie(csrf.cookie())
                        .header("X-XSRF-TOKEN", csrf.cookie().getValue())
                        .contentType("application/json")
                        .content(loginJson(username, password)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Authentication failed"));
    }

    private MvcResult performLogin(String username, MockHttpSession session, Cookie csrfCookie)
            throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfCookie.getValue())
                        .contentType("application/json")
                        .content(loginJson(username, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();
    }

    private CsrfExchange obtainCsrf(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-XSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isNotBlank();
        String responseToken = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("token").asText();
        return new CsrfExchange(session, cookie, responseToken);
    }

    private static void assertDeletedCookie(MvcResult result, String name) {
        Cookie cookie = result.getResponse().getCookie(name);
        assertThat(cookie).isNotNull();
        assertThat(cookie.getMaxAge()).isZero();
    }

    private record CsrfExchange(MockHttpSession session, Cookie cookie, String responseToken) {
    }

    private String loginJson(String username, String password) throws Exception {
        return objectMapper.writeValueAsString(Map.of("username", username, "password", password));
    }

    private void insertUser(
            String username,
            String fullName,
            String email,
            String status,
            Long departmentId) {
        jdbcTemplate.update("""
                INSERT INTO users (department_id, username, full_name, email, password_hash, status)
                VALUES (?, ?, ?, ?, ?, ?)
                """, departmentId, username, fullName, email, passwordEncoder.encode(PASSWORD), status);
    }

    private void grantRole(String username, long roleId) {
        jdbcTemplate.update("""
                INSERT INTO user_roles (user_id, role_id, granted_by)
                SELECT id, ?, 1 FROM users WHERE username = ?
                """, roleId, username);
    }

    private static String requiredEnvironment(String name) {
        var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for MySQL integration tests");
        }
        return value;
    }
}
