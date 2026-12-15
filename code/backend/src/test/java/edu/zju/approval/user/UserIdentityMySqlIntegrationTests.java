package edu.zju.approval.user;

import edu.zju.approval.auth.RegistrationRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

@SpringBootTest
@TestPropertySource(properties="spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named="STAGE2A_TEST_DB_URL",matches=".+")
class UserIdentityMySqlIntegrationTests {
    @Autowired UserIdentityService service;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean MembershipRequestMapper memberships;
    @Autowired PlatformTransactionManager transactionManager;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->required("STAGE2A_TEST_DB_URL"));r.add("spring.datasource.username",()->required("STAGE2A_TEST_DB_USERNAME"));r.add("spring.datasource.password",()->required("STAGE2A_TEST_DB_PASSWORD"));
        r.add("spring.flyway.enabled",()->true);r.add("app.persistence.enabled",()->true);
        r.add("mybatis.mapper-locations",()->"classpath*:mapper/*/*.xml");
    }

    @AfterEach void cleanup(){
        reset(memberships);
        jdbc.update("DELETE mr FROM membership_requests mr JOIN users u ON u.id=mr.user_id WHERE u.username LIKE 'identity.it.%'");
        jdbc.update("DELETE FROM users WHERE username LIKE 'identity.it.%'");
        jdbc.update("UPDATE departments SET status='ACTIVE' WHERE id=1");
    }

    @Test void concurrentRegistrationUsesDatabaseUniquenessAndLeavesOneCompleteAggregate() throws Exception {
        String username="identity.it.concurrent",email="identity.it.concurrent@example.test";
        var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var calls=List.of(1,2).stream().map(i->pool.submit(()->{start.await();try{service.register(new RegistrationRequest(username,"Concurrent",email,"Password-123",1L));return "OK";}catch(UserIdentityException e){return e.reason().name();}})).toList();
            start.countDown();var results=List.of(calls.get(0).get(),calls.get(1).get());
            assertThat(results).containsExactlyInAnyOrder("OK","IDENTITY_ALREADY_EXISTS");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username=?",Integer.class,username)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM membership_requests mr JOIN users u ON u.id=mr.user_id WHERE u.username=? AND mr.status='PENDING'",Integer.class,username)).isEqualTo(1);

            String sharedEmail="identity.it.shared@example.test";
            var emailStart=new CountDownLatch(1);
            var emailCalls=List.of("identity.it.email.one","identity.it.email.two").stream().map(name->pool.submit(()->{emailStart.await();try{service.register(new RegistrationRequest(name,"Concurrent Email",sharedEmail,"Password-123",1L));return "OK";}catch(UserIdentityException e){return e.reason().name();}})).toList();
            emailStart.countDown();var emailResults=List.of(emailCalls.get(0).get(),emailCalls.get(1).get());
            assertThat(emailResults).containsExactlyInAnyOrder("OK","IDENTITY_ALREADY_EXISTS");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email=?",Integer.class,sharedEmail)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM membership_requests mr JOIN users u ON u.id=mr.user_id WHERE u.email=? AND mr.status='PENDING'",Integer.class,sharedEmail)).isEqualTo(1);
        } finally {pool.shutdownNow();}
    }

    @Test void membershipFailureRollsBackInsertedUser() {
        String username="identity.it.rollback";
        doThrow(new DataAccessResourceFailureException("synthetic membership failure"))
                .when(memberships).insertDepartmentJoin(argThat(r->r.getUserId()>0));
        assertThatThrownBy(()->service.register(new RegistrationRequest(username,"Rollback","identity.it.rollback@example.test","Password-123",1L)))
                .isInstanceOfSatisfying(UserIdentityException.class,e->assertThat(e.reason()).isEqualTo(UserIdentityException.Reason.REGISTRATION_SERVICE_UNAVAILABLE));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username=?",Integer.class,username)).isZero();
    }

    @Test void registrationLosesRaceToDepartmentDeactivation() throws Exception {
        var changed=new CountDownLatch(1);var release=new CountDownLatch(1);var registrationStarted=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var disable=pool.submit(()->new TransactionTemplate(transactionManager).executeWithoutResult(status->{jdbc.update("UPDATE departments SET status='DISABLED' WHERE id=1");changed.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}));
            changed.await();
            var registration=pool.submit(()->{registrationStarted.countDown();try{service.register(new RegistrationRequest("identity.it.department.race","Race","identity.it.department.race@example.test","Password-123",1L));return "OK";}catch(UserIdentityException e){return e.reason().name();}});
            registrationStarted.await();release.countDown();disable.get();
            assertThat(registration.get()).isEqualTo("REQUESTED_DEPARTMENT_UNAVAILABLE");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username='identity.it.department.race'",Integer.class)).isZero();
        } finally {release.countDown();pool.shutdownNow();}
    }

    private static String required(String name){String value=System.getenv(name);if(value==null||value.isBlank())throw new IllegalStateException(name+" is required");return value;}
}
