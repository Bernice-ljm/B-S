package edu.zju.approval.user;

import edu.zju.approval.auth.RegistrationRequest;
import edu.zju.approval.auth.UpdateProfileRequest;
import edu.zju.approval.organization.DepartmentMapper;
import edu.zju.approval.organization.DepartmentRecord;
import edu.zju.approval.config.SystemConfigurationService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserIdentityServiceTests {
    private final UserMapper users=mock(UserMapper.class);
    private final DepartmentMapper departments=mock(DepartmentMapper.class);
    private final MembershipRequestMapper memberships=mock(MembershipRequestMapper.class);
    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder(4);
    private final UserIdentityService service=new UserIdentityService(users,departments,memberships,encoder);

    @Test void registrationNormalizesAndCreatesPendingUserAndMembership() {
        when(departments.findActiveByIdForUpdate(2L)).thenReturn(Optional.of(new DepartmentRecord(2L,"RND","研发部",null,"ACTIVE",null,null)));
        doAnswer(i->{i.getArgument(0,NewUserRow.class).setId(17L);return 1;}).when(users).insert(any());
        service.register(new RegistrationRequest("  New.User "," 新员工 "," NEW@Example.COM ","Password-123",2L));
        var user=argument(NewUserRow.class);verify(users).insert(user.capture());
        assertThat(user.getValue().getUsername()).isEqualTo("new.user");
        assertThat(user.getValue().getEmail()).isEqualTo("new@example.com");
        assertThat(user.getValue().getStatus()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(encoder.matches("Password-123",user.getValue().getPasswordHash())).isTrue();
        var membership=argument(NewMembershipRequestRow.class);verify(memberships).insertDepartmentJoin(membership.capture());
        assertThat(membership.getValue().getUserId()).isEqualTo(17L);
        assertThat(membership.getValue().getRequestedDepartmentId()).isEqualTo(2L);
        assertThat(membership.getValue().getRequestReason()).isEqualTo("@registration-role=EMPLOYEE");
    }

    @Test void registrationPersistsOnlyWhitelistedRequestedRoleMetadata() {
        when(departments.findActiveByIdForUpdate(2L)).thenReturn(Optional.of(new DepartmentRecord(2L,"RND","研发部",null,"ACTIVE",null,null)));
        doAnswer(i->{i.getArgument(0,NewUserRow.class).setId(18L);return 1;}).when(users).insert(any());
        service.register(new RegistrationRequest("finance.candidate","Finance","finance@example.com",
                "Password-123",2L,"FINANCE_APPROVER"));
        var membership=argument(NewMembershipRequestRow.class);verify(memberships).insertDepartmentJoin(membership.capture());
        assertThat(membership.getValue().getRequestReason()).isEqualTo("@registration-role=FINANCE_APPROVER");
    }

    @Test void organizationAdministratorRegistrationDoesNotRequireDepartmentInput() {
        var organizationScope = new DepartmentRecord(99L,"ORGANIZATION_SCOPE","全组织",null,"ACTIVE",null,null);
        when(departments.findByCode("ORGANIZATION_SCOPE")).thenReturn(Optional.of(organizationScope));
        when(departments.findActiveByIdForUpdate(99L)).thenReturn(Optional.of(organizationScope));
        doAnswer(i->{i.getArgument(0,NewUserRow.class).setId(19L);return 1;}).when(users).insert(any());

        service.register(new RegistrationRequest("global.admin","Global Admin","global.admin@example.com",
                "Password-123",null,"SYSTEM_ADMIN"));

        var membership=argument(NewMembershipRequestRow.class);verify(memberships).insertDepartmentJoin(membership.capture());
        assertThat(membership.getValue().getRequestedDepartmentId()).isEqualTo(99L);
        assertThat(membership.getValue().getRequestReason()).isEqualTo("@registration-role=SYSTEM_ADMIN");
    }

    @Test void registrationRejectsUnknownRequestedRoleBeforeWritingIdentity() {
        assertThatThrownBy(()->service.register(new RegistrationRequest("unknown.role","Name","unknown@example.com",
                "Password-123",2L,"DATABASE_OWNER")))
                .isInstanceOfSatisfying(UserIdentityException.class,e->
                        assertThat(e.reason()).isEqualTo(UserIdentityException.Reason.REQUESTED_ROLE_UNAVAILABLE));
        verifyNoInteractions(departments,users,memberships);
    }

    @Test void rejectsPasswordOverBcryptUtf8ByteLimit() {
        String password="密".repeat(25);
        assertThatThrownBy(()->service.register(new RegistrationRequest("new.user","Name","n@example.com",password,1L)))
                .isInstanceOfSatisfying(UserIdentityException.class,e->assertThat(e.reason()).isEqualTo(UserIdentityException.Reason.VALIDATION_FAILED));
        verifyNoInteractions(departments,users,memberships);
    }

    @Test void mapsUniqueConstraintWithoutLeakingConstraintDetails() {
        when(departments.findActiveByIdForUpdate(2L)).thenReturn(Optional.of(mock(DepartmentRecord.class)));
        when(users.existsByUsername(anyString())).thenReturn(false);when(users.existsByEmail(anyString(),isNull())).thenReturn(false);
        doThrow(new DuplicateKeyException("uk_users_email secret SQL")).when(users).insert(any());
        assertThatThrownBy(()->service.register(new RegistrationRequest("new.user","Name","n@example.com","Password-123",2L)))
                .isInstanceOfSatisfying(UserIdentityException.class,e->{assertThat(e.reason()).isEqualTo(UserIdentityException.Reason.IDENTITY_ALREADY_EXISTS);assertThat(e.getMessage()).doesNotContain("uk_users_email","SQL");});
    }

    @Test void rejectsUnavailableDepartment() {
        when(departments.findActiveByIdForUpdate(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.register(new RegistrationRequest("new.user","Name","n@example.com","Password-123",99L)))
                .isInstanceOfSatisfying(UserIdentityException.class,e->assertThat(e.reason()).isEqualTo(UserIdentityException.Reason.REQUESTED_DEPARTMENT_UNAVAILABLE));
        verify(users,never()).insert(any());
    }

    @Test void registrationCanBeClosedByAuditedSystemConfiguration() {
        SystemConfigurationService configuration=mock(SystemConfigurationService.class);
        when(configuration.current()).thenReturn(new SystemConfigurationService.Settings(
                "Enterprise",false,20,5,50L*1024*1024));
        var configuredService=new UserIdentityService(users,departments,memberships,encoder,configuration);
        assertThatThrownBy(()->configuredService.register(new RegistrationRequest(
                "new.user","Name","n@example.com","Password-123",2L)))
                .isInstanceOfSatisfying(UserIdentityException.class,e->
                        assertThat(e.reason()).isEqualTo(UserIdentityException.Reason.REGISTRATION_DISABLED));
        verifyNoInteractions(departments,users,memberships);
    }

    @Test void profilePatchRequiresAFieldAndOnlyUpdatesSubmittedColumn() {
        assertThatThrownBy(()->service.updateProfile(1L,new UpdateProfileRequest())).isInstanceOf(UserIdentityException.class);
        var patch=new UpdateProfileRequest();patch.setFullName(" 新姓名 ");service.updateProfile(1L,patch);
        verify(users).updateProfile(1L,"新姓名",null);
    }

    private static <T> org.mockito.ArgumentCaptor<T> argument(Class<T> type){return org.mockito.ArgumentCaptor.forClass(type);}
}
