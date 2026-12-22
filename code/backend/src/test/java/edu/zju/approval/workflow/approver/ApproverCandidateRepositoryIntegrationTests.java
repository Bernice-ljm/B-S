package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.transaction.TransactionalTestExecutionListener;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
@TestExecutionListeners(
        listeners = {DependencyInjectionTestExecutionListener.class, TransactionalTestExecutionListener.class},
        mergeMode = TestExecutionListeners.MergeMode.REPLACE_DEFAULTS)
@Transactional
class ApproverCandidateRepositoryIntegrationTests {
    private static final LocalDateTime JANUARY_START = LocalDateTime.of(2026, 1, 1, 0, 0);

    @Autowired
    private ApproverCandidateRepository repository;

    @Autowired
    private DirectUserCandidateQuery directUserCandidateQuery;

    @Autowired
    private DepartmentDutyCandidateQuery departmentDutyCandidateQuery;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> requiredEnvironment("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> requiredEnvironment("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> requiredEnvironment("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
        registry.add("app.persistence.enabled", () -> true);
    }

    @Test
    void returnsEveryAssignmentWithoutStatusFilteringSelectionOrUserDeduplication() {
        String duty = "CANDIDATE_MULTI";
        long disabledUser = insertUser(1, "candidate.disabled", ApproverUserStatus.DISABLED);
        long firstPosition = insertPosition(1, duty, JANUARY_START, null,
                ApprovalPositionStatus.ACTIVE);
        long secondPosition = insertPosition(1, duty, JANUARY_START.plusDays(1), null,
                ApprovalPositionStatus.DISABLED);
        long otherDepartmentPosition = insertPosition(2, duty, JANUARY_START, null,
                ApprovalPositionStatus.ACTIVE);
        long otherDutyPosition = insertPosition(1, "CANDIDATE_OTHER", JANUARY_START, null,
                ApprovalPositionStatus.ACTIVE);

        long primary = insertAssignment(firstPosition, 2, PositionAssignmentType.PRIMARY,
                JANUARY_START, null);
        long backup = insertAssignment(firstPosition, 3, PositionAssignmentType.BACKUP,
                JANUARY_START, null);
        long sameUserAgain = insertAssignment(secondPosition, 2, PositionAssignmentType.BACKUP,
                JANUARY_START.plusDays(1), null);
        long disabled = insertAssignment(secondPosition, disabledUser, PositionAssignmentType.BACKUP,
                JANUARY_START.plusDays(2), null);
        insertAssignment(otherDepartmentPosition, 4, PositionAssignmentType.BACKUP,
                JANUARY_START, null);
        insertAssignment(otherDutyPosition, 7, PositionAssignmentType.BACKUP,
                JANUARY_START, null);

        var candidates = repository.findEffectiveAssignments(
                1, duty, LocalDateTime.of(2026, 1, 10, 0, 0));

        assertThat(candidates).extracting(ApproverCandidateRecord::assignmentId)
                .containsExactly(primary, backup, sameUserAgain, disabled);
        assertThat(candidates).extracting(ApproverCandidateRecord::assignmentType)
                .containsExactly(PositionAssignmentType.PRIMARY, PositionAssignmentType.BACKUP,
                        PositionAssignmentType.BACKUP, PositionAssignmentType.BACKUP);
        assertThat(candidates).filteredOn(candidate -> candidate.userId() == 2).hasSize(2);
        assertThat(candidates).extracting(ApproverCandidateRecord::userStatus)
                .contains(ApproverUserStatus.DISABLED);
        assertThat(candidates).extracting(ApproverCandidateRecord::positionStatus)
                .contains(ApprovalPositionStatus.DISABLED);
        assertThat(candidates).extracting(ApproverCandidateRecord::departmentStatus)
                .containsOnly(DepartmentStatus.ACTIVE);
        assertThat(candidates).allSatisfy(candidate -> {
            assertThat(candidate.departmentId()).isEqualTo(1);
            assertThat(candidate.dutyKey()).isEqualTo(duty);
        });

        long disabledDepartment = insertDepartment("CANDIDATE_DISABLED", DepartmentStatus.DISABLED);
        long disabledDepartmentPosition = insertPosition(disabledDepartment, duty, JANUARY_START,
                null, ApprovalPositionStatus.ACTIVE);
        insertAssignment(disabledDepartmentPosition, 2, PositionAssignmentType.BACKUP,
                JANUARY_START, null);
        assertThat(repository.findEffectiveAssignments(disabledDepartment, duty,
                LocalDateTime.of(2026, 1, 10, 0, 0)))
                .extracting(ApproverCandidateRecord::departmentStatus)
                .containsExactly(DepartmentStatus.DISABLED);
    }

    @Test
    void appliesLeftClosedRightOpenPositionAndAssignmentPeriods() {
        String positionDuty = "CANDIDATE_POSITION_TIME";
        LocalDateTime positionStart = LocalDateTime.of(2026, 3, 1, 10, 0);
        LocalDateTime assignmentStart = positionStart;
        LocalDateTime positionEnd = positionStart.plusDays(9);
        long position = insertPosition(1, positionDuty, positionStart, positionEnd,
                ApprovalPositionStatus.ACTIVE);
        long assignment = insertAssignment(position, 2, PositionAssignmentType.BACKUP,
                assignmentStart, null);

        assertThat(repository.findEffectiveAssignments(1, positionDuty,
                positionStart.minusNanos(1_000_000))).isEmpty();
        assertThat(repository.findEffectiveAssignments(1, positionDuty, assignmentStart))
                .extracting(ApproverCandidateRecord::assignmentId).containsExactly(assignment);
        assertThat(repository.findEffectiveAssignments(1, positionDuty,
                positionEnd.minusNanos(1_000_000))).hasSize(1);
        assertThat(repository.findEffectiveAssignments(1, positionDuty, positionEnd)).isEmpty();

        String assignmentDuty = "CANDIDATE_ASSIGNMENT_TIME";
        LocalDateTime endedAt = LocalDateTime.of(2026, 4, 5, 12, 0);
        LocalDateTime startedAt = endedAt.minusDays(4);
        long openPosition = insertPosition(1, assignmentDuty, JANUARY_START, null,
                ApprovalPositionStatus.ACTIVE);
        long endedAssignment = insertAssignment(openPosition, 3, PositionAssignmentType.BACKUP,
                startedAt, endedAt);
        assertThat(repository.findEffectiveAssignments(1, assignmentDuty,
                startedAt.minusNanos(1_000_000))).isEmpty();
        assertThat(repository.findEffectiveAssignments(1, assignmentDuty, startedAt))
                .extracting(ApproverCandidateRecord::assignmentId).containsExactly(endedAssignment);
        assertThat(repository.findEffectiveAssignments(1, assignmentDuty,
                endedAt.minusNanos(1_000_000)))
                .extracting(ApproverCandidateRecord::assignmentId).containsExactly(endedAssignment);
        assertThat(repository.findEffectiveAssignments(1, assignmentDuty, endedAt)).isEmpty();
    }

    @Test
    void readsSafeUserIdentityAndPreservesDisabledStatus() {
        var existing = repository.findUserById(2).orElseThrow();
        assertThat(existing.username()).isEqualTo("employee.rd");
        assertThat(existing.userStatus()).isEqualTo(ApproverUserStatus.ACTIVE);
        assertThat(repository.findUserById(999_999)).isEmpty();

        long disabledId = insertUser(1, "candidate.user.lookup", ApproverUserStatus.DISABLED);
        assertThat(repository.findUserById(disabledId).orElseThrow().userStatus())
                .isEqualTo(ApproverUserStatus.DISABLED);
        assertThat(Arrays.stream(ApproverUserRecord.class.getRecordComponents())
                .map(component -> component.getName())).doesNotContain("passwordHash");
    }

    @Test
    void directUserQueryUsesRepositoryIdentityLookupAndPreservesExistenceAndStatus() {
        long disabledId = insertUser(1, "candidate.direct.lookup", ApproverUserStatus.DISABLED);

        assertThat(directUserCandidateQuery.findSpecifiedUser(
                new edu.zju.approval.workflow.definition.DirectUserRule(disabledId)))
                .get()
                .extracting(ApproverUserRecord::userId, ApproverUserRecord::userStatus)
                .containsExactly(disabledId, ApproverUserStatus.DISABLED);
        assertThat(directUserCandidateQuery.findSpecifiedUser(
                new edu.zju.approval.workflow.definition.DirectUserRule(999_998))).isEmpty();
    }

    @Test
    void departmentDutyQueryReturnsCompleteUnfilteredAssignmentRecords() {
        String duty = "CANDIDATE_QUERY_ENTRY";
        long disabledUser = insertUser(1, "candidate.query.disabled", ApproverUserStatus.DISABLED);
        long activePosition = insertPosition(1, duty, JANUARY_START, null,
                ApprovalPositionStatus.ACTIVE);
        LocalDateTime secondPositionStart = JANUARY_START.plusDays(1);
        long disabledPosition = insertPosition(1, duty, secondPositionStart, null,
                ApprovalPositionStatus.DISABLED);
        long primary = insertAssignment(activePosition, disabledUser,
                PositionAssignmentType.PRIMARY, JANUARY_START, null);
        long backupForSameUser = insertAssignment(disabledPosition, disabledUser,
                PositionAssignmentType.BACKUP, JANUARY_START, null);

        var candidates = departmentDutyCandidateQuery.findCandidates(
                1, new ApplicantDepartmentDutyRule(duty), secondPositionStart);

        assertThat(candidates).extracting(ApproverCandidateRecord::assignmentId)
                .containsExactly(primary, backupForSameUser);
        assertThat(candidates).extracting(ApproverCandidateRecord::userId)
                .containsExactly(disabledUser, disabledUser);
        assertThat(candidates).extracting(ApproverCandidateRecord::assignmentType)
                .containsExactly(PositionAssignmentType.PRIMARY, PositionAssignmentType.BACKUP);
        assertThat(candidates).extracting(ApproverCandidateRecord::userStatus)
                .containsOnly(ApproverUserStatus.DISABLED);
        assertThat(candidates).extracting(ApproverCandidateRecord::positionStatus)
                .containsExactly(ApprovalPositionStatus.ACTIVE, ApprovalPositionStatus.DISABLED);
    }

    @Test
    void bindsDutyKeyAsDataInsteadOfSql() {
        assertThat(repository.findEffectiveAssignments(1,
                "DEPARTMENT_MANAGER' OR '1'='1", LocalDateTime.of(2026, 6, 1, 0, 0)))
                .isEmpty();
    }

    @Test
    void inheritsTheNearestConfiguredDepartmentApprover() {
        String duty = "CANDIDATE_HIERARCHY";
        long parent = insertDepartment("CANDIDATE_PARENT", DepartmentStatus.ACTIVE);
        long child = insertDepartment("CANDIDATE_CHILD", DepartmentStatus.ACTIVE);
        jdbcTemplate.update("UPDATE departments SET parent_id=? WHERE id=?", parent, child);
        long parentPosition = insertPosition(parent, duty, JANUARY_START, null,
                ApprovalPositionStatus.ACTIVE);
        long parentAssignment = insertAssignment(parentPosition, 2,
                PositionAssignmentType.PRIMARY, JANUARY_START, null);

        assertThat(repository.findEffectiveAssignments(child, duty, JANUARY_START.plusDays(1)))
                .extracting(ApproverCandidateRecord::assignmentId)
                .containsExactly(parentAssignment);

        long childPosition = insertPosition(child, duty, JANUARY_START, null,
                ApprovalPositionStatus.ACTIVE);
        long childAssignment = insertAssignment(childPosition, 3,
                PositionAssignmentType.PRIMARY, JANUARY_START, null);

        assertThat(repository.findEffectiveAssignments(child, duty, JANUARY_START.plusDays(1)))
                .extracting(ApproverCandidateRecord::assignmentId)
                .containsExactly(childAssignment);
    }

    private long insertUser(long departmentId, String username, ApproverUserStatus status) {
        var keys = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO users
                        (department_id, username, full_name, email, password_hash, status)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, departmentId);
            statement.setString(2, username);
            statement.setString(3, "Candidate Test User");
            statement.setString(4, username + "@example.test");
            statement.setString(5,
                    "$2a$12$rx8roAi/WDCTSkqS/mg3xuKpNS9As9x.WkFjFeByUFdqGUZad.6om");
            statement.setString(6, status.name());
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private long insertDepartment(String code, DepartmentStatus status) {
        var keys = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO departments (department_code, name, status)
                    VALUES (?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, code);
            statement.setString(2, "Candidate Test Department");
            statement.setString(3, status.name());
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private long insertPosition(long departmentId, String dutyKey, LocalDateTime effectiveFrom,
                                LocalDateTime effectiveUntil, ApprovalPositionStatus status) {
        var keys = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO approval_positions
                        (department_id, duty_key, effective_from, effective_to, status)
                    VALUES (?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, departmentId);
            statement.setString(2, dutyKey);
            statement.setObject(3, effectiveFrom);
            statement.setObject(4, effectiveUntil);
            statement.setString(5, status.name());
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private long insertAssignment(long positionId, long userId, PositionAssignmentType type,
                                  LocalDateTime effectiveFrom, LocalDateTime effectiveUntil) {
        var keys = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO position_assignments
                        (position_id, user_id, assignment_type, assigned_at, ended_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, positionId);
            statement.setLong(2, userId);
            statement.setString(3, type.name());
            statement.setObject(4, effectiveFrom);
            statement.setObject(5, effectiveUntil);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private static String requiredEnvironment(String name) {
        var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for MySQL integration tests");
        }
        return value;
    }
}
