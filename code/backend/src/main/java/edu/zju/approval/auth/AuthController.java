package edu.zju.approval.auth;

import edu.zju.approval.user.UserProfile;
import edu.zju.approval.user.UserQueryService;
import edu.zju.approval.user.UserIdentityService;
import edu.zju.approval.user.MembershipRequestMapper;
import edu.zju.approval.user.DepartmentReapplicationService;
import edu.zju.approval.organization.DepartmentMapper;
import edu.zju.approval.role.RoleMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Instant;
import edu.zju.approval.web.ApiError;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final UserQueryService userQueryService;
    private final UserIdentityService userIdentityService;
    private final DepartmentMapper departmentMapper;
    private final MembershipRequestMapper membershipRequestMapper;
    private final RoleMapper roleMapper;
    private final DepartmentReapplicationService reapplicationService;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final UserAvatarService userAvatarService;

    public AuthController(
            AuthenticationManager authenticationManager,
            UserQueryService userQueryService,
            UserIdentityService userIdentityService,
            DepartmentMapper departmentMapper,
            MembershipRequestMapper membershipRequestMapper,
            RoleMapper roleMapper,
            DepartmentReapplicationService reapplicationService,
            SessionAuthenticationStrategy sessionAuthenticationStrategy,
            SecurityContextRepository securityContextRepository,
            UserAvatarService userAvatarService) {
        this.authenticationManager = authenticationManager;
        this.userQueryService = userQueryService;
        this.userIdentityService = userIdentityService;
        this.departmentMapper = departmentMapper;
        this.membershipRequestMapper = membershipRequestMapper;
        this.roleMapper = roleMapper;
        this.reapplicationService = reapplicationService;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityContextRepository = securityContextRepository;
        this.userAvatarService = userAvatarService;
    }

    @GetMapping("/registration-options")
    Map<String, Object> registrationOptions() {
        var roles = RegistrationRolePolicy.options().stream()
                .filter(option -> roleMapper.findByRoleKey(option.roleKey())
                        .map(role -> "ACTIVE".equals(role.status())).orElse(false))
                .toList();
        return Map.of(
                "departments", departmentMapper.findActiveForRegistration().stream()
                        .map(d -> new DepartmentOption(d.id(), d.departmentCode(), d.name())).toList(),
                "roles", roles);
    }

    @PostMapping("/register")
    ResponseEntity<AuthResponse> register(@Valid @RequestBody RegistrationRequest request) {
        long id = userIdentityService.register(request);
        var profile = userQueryService.findProfileById(id).orElseThrow();
        return ResponseEntity.status(201).body(toResponse(profile, Set.of()));
    }

    @GetMapping("/csrf")
    CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getParameterName(), token.getToken());
    }

    @PostMapping("/department-join-requests")
    ResponseEntity<MembershipRequestResponse> reapply(@Valid @RequestBody DepartmentReapplicationRequest request) {
        var user = CurrentUser.get().orElseThrow();
        var m = reapplicationService.reapply(user.userId(), request.requestedDepartmentId());
        return ResponseEntity.status(201).body(new MembershipRequestResponse(m.id(), m.requestType(), m.status(),
                new DepartmentOption(m.requestedDepartmentId(), m.requestedDepartmentCode(), m.requestedDepartmentName())));
    }

    @PostMapping("/login")
    AuthResponse login(
            @Valid @RequestBody LoginRequest requestBody,
            HttpServletRequest request,
            HttpServletResponse response) {
        var verified = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        requestBody.username(), requestBody.password()));
        UserProfile profile = userQueryService.findProfileByUsername(verified.getName())
                .orElseThrow(() -> new IllegalStateException("Authenticated user is unavailable"));
        var roleKeys = new LinkedHashSet<String>();
        profile.roles().stream()
                .filter(role -> "ACTIVE".equals(role.status()))
                .forEach(role -> roleKeys.add(role.roleKey()));
        var principal = new AuthenticatedUser(
                profile.id(), profile.username(), profile.fullName(),
                profile.department() == null ? null : profile.department().id(), roleKeys, profile.status(),
                userQueryService.findAuthenticationRecordById(profile.id()).orElseThrow().authorizationVersion());
        var authorities = roleKeys.stream()
                .map(DatabaseUserDetailsService::authorityName)
                .map(SimpleGrantedAuthority::new)
                .toList();
        var established = UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);

        sessionAuthenticationStrategy.onAuthentication(established, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(established);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        return toResponse(profile, roleKeys);
    }

    @PatchMapping("/me")
    ResponseEntity<?> updateMe(@RequestBody UpdateProfileRequest request) {
        var currentUser = CurrentUser.get();
        if (currentUser.isEmpty()) {
            return authenticationRequired();
        }
        userIdentityService.updateProfile(currentUser.orElseThrow().userId(), request);
        var profile = userQueryService.findProfileById(
                currentUser.orElseThrow().userId()).orElseThrow();
        return ResponseEntity.ok(toResponse(profile, currentUser.orElseThrow().roleKeys()));
    }

    @GetMapping("/me")
    ResponseEntity<?> me() {
        var currentUser = CurrentUser.get();
        if (currentUser.isEmpty()) {
            return authenticationRequired();
        }
        return userQueryService.findProfileById(currentUser.orElseThrow().userId())
                .<ResponseEntity<?>>map(profile -> ResponseEntity.ok(
                        toResponse(profile, currentUser.orElseThrow().roleKeys())))
                .orElseGet(this::authenticationRequired);
    }

    private ResponseEntity<ApiError> authenticationRequired() {
        return ResponseEntity.status(401).body(new ApiError(
                "AUTHENTICATION_REQUIRED", "Authentication required", "/api/auth/me", Instant.now()));
    }

    private AuthResponse toResponse(UserProfile profile, java.util.Set<String> roleKeys) {
        var membership = membershipRequestMapper.findLatestDepartmentJoinByUserId(profile.id())
                .map(m -> new MembershipRequestResponse(m.id(), m.requestType(), m.status(),
                        new DepartmentOption(m.requestedDepartmentId(), m.requestedDepartmentCode(), m.requestedDepartmentName())))
                .orElse(null);
        long avatarVersion = userAvatarService.version(profile.id());
        return new AuthResponse(
                profile.id(), profile.username(), profile.fullName(), profile.email(),
                profile.status(), profile.department(), roleKeys, membership,
                avatarVersion == 0L ? null : avatarVersion);
    }
}
