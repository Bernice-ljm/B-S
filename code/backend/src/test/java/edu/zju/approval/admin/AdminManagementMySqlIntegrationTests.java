package edu.zju.approval.admin;

import edu.zju.approval.auth.RegistrationRequest;
import edu.zju.approval.user.DepartmentReapplicationService;
import edu.zju.approval.user.UserIdentityService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties={
        "spring.autoconfigure.exclude=",
        "app.storage.attachment-root=${java.io.tmpdir}/enterprise-approval-admin-it"
})
@EnabledIfEnvironmentVariable(named="STAGE2A_TEST_DB_URL",matches=".+")
class AdminManagementMySqlIntegrationTests {
    @Autowired IdentityReviewCommandService reviewCommands; @Autowired AdminUserCommandService userCommands;
    @Autowired IdentityReviewQueryService reviewQueries; @Autowired AdminDirectoryQueryService directoryQueries;
    @Autowired AdminBootstrapService bootstrap; @Autowired UserIdentityService identities;
    @Autowired DepartmentReapplicationService reapplications; @Autowired JdbcTemplate jdbc;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",()->required("STAGE2A_TEST_DB_URL"));r.add("spring.datasource.username",()->required("STAGE2A_TEST_DB_USERNAME"));r.add("spring.datasource.password",()->required("STAGE2A_TEST_DB_PASSWORD"));r.add("spring.flyway.enabled",()->true);r.add("app.persistence.enabled",()->true);r.add("mybatis.mapper-locations",()->"classpath*:mapper/*/*.xml");}

    @AfterEach void cleanup(){
        jdbc.update("DELETE a FROM admin_audit_logs a LEFT JOIN users u ON u.id=a.target_id LEFT JOIN users actor ON actor.id=a.actor_id WHERE u.username LIKE 'admin.it.%' OR actor.username LIKE 'admin.it.%' OR a.reason LIKE 'admin-it-%'");
        jdbc.update("DELETE i FROM idempotency_records i JOIN membership_requests mr ON mr.id=i.resource_id JOIN users u ON u.id=mr.user_id WHERE u.username LIKE 'admin.it.%' AND i.operation IN ('IDENTITY_APPROVE','IDENTITY_REJECT')");
        jdbc.update("DELETE i FROM idempotency_records i JOIN users u ON u.id=i.resource_id WHERE u.username LIKE 'admin.it.%' AND i.operation IN ('USER_DISABLE','USER_RESTORE','ROLE_GRANT','ROLE_REVOKE')");
        jdbc.update("DELETE ur FROM user_roles ur JOIN users u ON u.id=ur.user_id WHERE u.username LIKE 'admin.it.%'");
        jdbc.update("DELETE mr FROM membership_requests mr JOIN users u ON u.id=mr.user_id WHERE u.username LIKE 'admin.it.%'");
        jdbc.update("DELETE FROM users WHERE username LIKE 'admin.it.%'");
    }

    @Test void approvalAtomicallyActivatesAssignsDepartmentRoleVersionAndFourAudits(){
        long user=register("approve");long request=request(user);var result=reviewCommands.approve(1,request,"admin-it-approve",UUID.randomUUID().toString());
        assertThat(result.status()).isEqualTo("APPROVED");assertThat(result.user().status()).isEqualTo("ACTIVE");assertThat(result.user().formalDepartment().id()).isEqualTo(1);assertThat(result.user().roleKeys()).containsExactly("EMPLOYEE");
        assertThat(jdbc.queryForObject("SELECT authorization_version FROM users WHERE id=?",Long.class,user)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE reason='admin-it-approve'",Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT operation_id) FROM admin_audit_logs WHERE reason='admin-it-approve'",Integer.class)).isEqualTo(1);
    }

    @Test void approvalGrantsRequestedElevatedRoleOnlyAfterAdministratorDecision(){
        long user=identities.register(new RegistrationRequest("admin.it.finance","Admin IT",
                "admin.it.finance@example.test","Password-123",1L,"FINANCE_APPROVER"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_roles WHERE user_id=?",Integer.class,user)).isZero();
        var pending=reviewQueries.get(1,request(user));
        assertThat(pending.requestedRole().roleKey()).isEqualTo("FINANCE_APPROVER");
        var approved=reviewCommands.approve(1,request(user),"admin-it-finance-approve",UUID.randomUUID().toString());
        assertThat(approved.user().roleKeys()).containsExactly("EMPLOYEE","FINANCE_APPROVER");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE reason='admin-it-finance-approve'",Integer.class)).isEqualTo(5);
    }

    @Test void rejectionAllowsOneReapplicationAndProducesUserActorAudit(){
        long user=register("reapply");reviewCommands.reject(1,request(user),"admin-it-reject",UUID.randomUUID().toString());
        var detail=directoryQueries.user(user);assertThat(detail.recentIdentityRequest()).isNotNull();assertThat(detail.recentIdentityRequest().status()).isEqualTo("REJECTED");assertThat(detail.recentIdentityRequest().reviewReason()).isEqualTo("admin-it-reject");
        var next=reapplications.reapply(user,2);
        assertThat(next.status()).isEqualTo("PENDING");assertThat(next.requestedDepartmentId()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE action='DEPARTMENT_REAPPLIED' AND actor_id=? AND idempotency_record_id IS NULL",Integer.class,user)).isEqualTo(1);
        assertThatThrownBy(()->reapplications.reapply(user,2)).isInstanceOf(AdminManagementException.class).extracting("reason").isEqualTo(AdminManagementException.Reason.MEMBERSHIP_REQUEST_PENDING);
    }

    @Test void roleChangesIncrementVersionAndIdempotentReplayDoesNotDuplicateAudit(){
        long user=register("roles");reviewCommands.approve(1,request(user),"admin-it-role-approve",UUID.randomUUID().toString());String key=UUID.randomUUID().toString();
        var first=userCommands.changeRole(1,user,"FINANCE_APPROVER","admin-it-role",key,true);
        userCommands.changeRole(1,user,"ENTERPRISE_APPROVER","admin-it-role-later",UUID.randomUUID().toString(),true);
        var replay=userCommands.changeRole(1,user,"FINANCE_APPROVER","admin-it-role",key,true);
        assertThat(first).isEqualTo(replay);assertThat(replay.roleKeys()).doesNotContain("ENTERPRISE_APPROVER");assertThat(directoryQueries.user(user).roleKeys()).contains("ENTERPRISE_APPROVER");
        assertThat(jdbc.queryForObject("SELECT authorization_version FROM users WHERE id=?",Long.class,user)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE reason='admin-it-role'",Integer.class)).isEqualTo(1);
    }

    @Test void disablingAdministratorRevokesRoleAndRestoreDoesNotReturnIt(){
        long user=register("disable");reviewCommands.approve(1,request(user),"admin-it-disable-approve",UUID.randomUUID().toString());userCommands.changeRole(1,user,"SYSTEM_ADMIN","admin-it-grant-admin",UUID.randomUUID().toString(),true);
        var disabled=userCommands.disable(1,user,"admin-it-disable",UUID.randomUUID().toString());assertThat(disabled.status()).isEqualTo("DISABLED");assertThat(disabled.roleKeys()).doesNotContain("SYSTEM_ADMIN");
        var restored=userCommands.restore(1,user,"admin-it-restore",UUID.randomUUID().toString());assertThat(restored.status()).isEqualTo("ACTIVE");assertThat(restored.roleKeys()).doesNotContain("SYSTEM_ADMIN");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE reason='admin-it-disable'",Integer.class)).isEqualTo(2);
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void bootstrapAtomicallyCompletesMarkerCompositeAuditsAndSyntheticRetirement(){
        long user=register("bootstrap");bootstrap.bootstrap("admin.it.bootstrap","admin-it-bootstrap","OS:integration-test");
        assertThat(jdbc.queryForObject("SELECT completed_at IS NOT NULL FROM bootstrap_completion_records WHERE marker_key='INITIAL_SYSTEM_ADMIN'",Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE operation_id=(SELECT operation_id FROM bootstrap_completion_records WHERE marker_key='INITIAL_SYSTEM_ADMIN')",Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id=1",String.class)).isEqualTo("DISABLED");
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id=?",String.class,user)).isEqualTo("ACTIVE");
        assertThat(directoryQueries.user(user).roleKeys()).contains("EMPLOYEE","SYSTEM_ADMIN");
    }

    @Test void concurrentReviewAllowsExactlyOneTerminalDecision() throws Exception {
        long user=register("concurrent"),request=request(user);var start=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{var calls=java.util.List.of(true,false).stream().map(approve->pool.submit(()->{start.await();try{if(approve)reviewCommands.approve(1,request,"admin-it-concurrent",UUID.randomUUID().toString());else reviewCommands.reject(1,request,"admin-it-concurrent",UUID.randomUUID().toString());return "OK";}catch(AdminManagementException e){return e.reason().name();}})).toList();start.countDown();var outcomes=java.util.List.of(calls.get(0).get(),calls.get(1).get());assertThat(outcomes).contains("OK");assertThat(outcomes.stream().filter("OK"::equals).count()).isEqualTo(1);assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT status) FROM membership_requests WHERE id=? AND status IN ('APPROVED','REJECTED')",Integer.class,request)).isEqualTo(1);}finally{pool.shutdownNow();}
    }

    @Test void hierarchicalReviewScopeSeparatesRootGlobalAndDepartmentAdministrators(){
        long departmentAdmin=identities.register(new RegistrationRequest("admin.it.department","Department Admin",
                "admin.it.department@example.test","Password-123",1L,"DEPARTMENT_ADMIN"));
        reviewCommands.approve(1,request(departmentAdmin),"admin-it-department-admin",UUID.randomUUID().toString());
        long sameDepartment=register("same-department");
        long otherDepartment=identities.register(new RegistrationRequest("admin.it.other","Other Department",
                "admin.it.other@example.test","Password-123",2L,"EMPLOYEE"));
        long globalCandidate=identities.register(new RegistrationRequest("admin.it.global","Global Admin",
                "admin.it.global@example.test","Password-123",1L,"SYSTEM_ADMIN"));
        long root=jdbc.queryForObject("SELECT id FROM users WHERE username='root.approver'",Long.class);

        assertThat(reviewQueries.list(departmentAdmin,"PENDING",null,null,0,20).items())
                .extracting(item->item.user().userId()).containsExactly(sameDepartment);
        assertThatThrownBy(()->reviewQueries.get(departmentAdmin,request(otherDepartment)))
                .isInstanceOfSatisfying(AdminManagementException.class,e->
                        assertThat(e.reason()).isEqualTo(AdminManagementException.Reason.IDENTITY_REVIEW_ACCESS_DENIED));
        assertThatThrownBy(()->reviewCommands.approve(1,request(globalCandidate),"admin-it-global-denied",UUID.randomUUID().toString()))
                .isInstanceOfSatisfying(AdminManagementException.class,e->
                        assertThat(e.reason()).isEqualTo(AdminManagementException.Reason.IDENTITY_REVIEW_ACCESS_DENIED));
        assertThat(reviewQueries.list(root,"PENDING",null,null,0,20).items())
                .extracting(item->item.user().userId()).containsExactly(globalCandidate);
        assertThat(reviewCommands.approve(root,request(globalCandidate),"admin-it-root-approve",UUID.randomUUID().toString())
                .user().roleKeys()).contains("EMPLOYEE","SYSTEM_ADMIN");
    }

    @Test void roleCatalogReservesSystemAdministratorGovernanceForRoot(){
        long root=jdbc.queryForObject("SELECT id FROM users WHERE username='root.approver'",Long.class);

        assertThat(directoryQueries.roles(1)).extracting(AdminModels.RoleView::roleKey)
                .doesNotContain("ROOT_ADMIN","SYSTEM_ADMIN");
        assertThat(directoryQueries.roles(root)).extracting(AdminModels.RoleView::roleKey)
                .contains("SYSTEM_ADMIN").doesNotContain("ROOT_ADMIN");
    }

    private long register(String suffix){return identities.register(new RegistrationRequest("admin.it."+suffix,"Admin IT","admin.it."+suffix+"@example.test","Password-123",1L));}
    private long request(long user){return jdbc.queryForObject("SELECT id FROM membership_requests WHERE user_id=? AND status='PENDING'",Long.class,user);}
    private static String required(String n){String v=System.getenv(n);if(v==null||v.isBlank())throw new IllegalStateException(n+" is required");return v;}
}

