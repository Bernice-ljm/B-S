package edu.zju.approval.user;

import edu.zju.approval.auth.RegistrationRequest;
import edu.zju.approval.auth.UpdateProfileRequest;
import edu.zju.approval.organization.DepartmentMapper;
import edu.zju.approval.config.SystemConfigurationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

import static edu.zju.approval.user.UserIdentityException.Reason.*;

@Service
@ConditionalOnProperty(name="app.persistence.enabled", havingValue="true", matchIfMissing=true)
public class UserIdentityService {
    private static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9._-]{2,63}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+");
    private final UserMapper users; private final DepartmentMapper departments;
    private final MembershipRequestMapper memberships; private final PasswordEncoder passwords;
    private final SystemConfigurationService systemConfiguration;
    public UserIdentityService(UserMapper users, DepartmentMapper departments,
                               MembershipRequestMapper memberships, PasswordEncoder passwords) {
        this(users, departments, memberships, passwords, null);
    }
    @Autowired
    public UserIdentityService(UserMapper users, DepartmentMapper departments,
                               MembershipRequestMapper memberships, PasswordEncoder passwords,
                               SystemConfigurationService systemConfiguration) {
        this.users=users; this.departments=departments; this.memberships=memberships; this.passwords=passwords;
        this.systemConfiguration=systemConfiguration;
    }

    @Transactional
    public long register(RegistrationRequest request) {
        if (systemConfiguration != null && !systemConfiguration.current().registrationEnabled()) {
            throw new UserIdentityException(REGISTRATION_DISABLED,
                    "Account registration is currently disabled by system configuration");
        }
        String username=normalizeUsername(request.username()); String name=normalizeName(request.fullName());
        String email=normalizeEmail(request.email()); validatePassword(request.password());
        try {
            if (request.requestedDepartmentId()==null || request.requestedDepartmentId()<=0 ||
                    departments.findActiveByIdForUpdate(request.requestedDepartmentId()).isEmpty())
                throw new UserIdentityException(REQUESTED_DEPARTMENT_UNAVAILABLE, "Requested department is unavailable");
            if (users.existsByUsername(username) || users.existsByEmail(email, null)) conflict();
            var row=new NewUserRow(username,name,email,passwords.encode(request.password()),"PENDING_CONFIRMATION");
            users.insert(row);
            var membership=new NewMembershipRequestRow(row.getId(), request.requestedDepartmentId());
            memberships.insertDepartmentJoin(membership);
            return row.getId();
        } catch (UserIdentityException e) { throw e; }
        catch (DuplicateKeyException e) { throw new UserIdentityException(IDENTITY_ALREADY_EXISTS,"Username or email is already in use",e); }
        catch (DataAccessException e) { throw new UserIdentityException(REGISTRATION_SERVICE_UNAVAILABLE,"Registration service unavailable",e); }
    }

    @Transactional
    public void updateProfile(long id, UpdateProfileRequest request) {
        if (!request.isFullNamePresent() && !request.isEmailPresent()) invalid();
        String name=request.isFullNamePresent()?normalizeName(request.getFullName()):null;
        String email=request.isEmailPresent()?normalizeEmail(request.getEmail()):null;
        try {
            if (email!=null && users.existsByEmail(email,id)) conflict();
            users.updateProfile(id,name,email);
        } catch (UserIdentityException e) { throw e; }
        catch (DuplicateKeyException e) { throw new UserIdentityException(IDENTITY_ALREADY_EXISTS,"Username or email is already in use",e); }
        catch (DataAccessException e) { throw new UserIdentityException(PROFILE_SERVICE_UNAVAILABLE,"Profile service unavailable",e); }
    }
    public static String normalizeUsername(String v) { if(v==null) invalid(); v=v.trim().toLowerCase(Locale.ROOT); if(!USERNAME.matcher(v).matches()) invalid(); return v; }
    public static String normalizeEmail(String v) { if(v==null) invalid(); v=v.trim().toLowerCase(Locale.ROOT); if(v.length()>254||!EMAIL.matcher(v).matches()) invalid(); return v; }
    public static String normalizeName(String v) { if(v==null) invalid(); v=v.trim(); if(v.isEmpty()||v.length()>100||v.chars().anyMatch(Character::isISOControl)) invalid(); return v; }
    static void validatePassword(String v) { if(v==null||v.length()<8||v.length()>72||v.getBytes(StandardCharsets.UTF_8).length>72) invalid(); }
    private static void conflict(){throw new UserIdentityException(IDENTITY_ALREADY_EXISTS,"Username or email is already in use");}
    private static void invalid(){throw new UserIdentityException(VALIDATION_FAILED,"Request validation failed");}
}
