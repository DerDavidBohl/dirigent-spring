package org.davidbohl.dirigent.auth;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.davidbohl.dirigent.auth.dto.AuthOptionsResponse;
import org.davidbohl.dirigent.auth.dto.AuthenticatedUserResponse;
import org.davidbohl.dirigent.auth.dto.MachineTokenCreateRequest;
import org.davidbohl.dirigent.auth.dto.MachineTokenCreatedResponse;
import org.davidbohl.dirigent.auth.dto.MachineTokenSummary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final MachineTokenService tokenService;
    private final boolean oidcEnabled;
    private final boolean localLoginEnabled;

    public AuthController(MachineTokenService tokenService, OidcClientProperties oidcClientProperties,
                          @Value("${dirigent.auth.local-login-enabled:true}") boolean localLoginEnabled) {
        this.tokenService = tokenService;
        this.oidcEnabled = oidcClientProperties.isEnabled();
        this.localLoginEnabled = localLoginEnabled;
    }

    @GetMapping("/options")
    public AuthOptionsResponse getOptions() {
        return new AuthOptionsResponse(oidcEnabled, oidcEnabled ? "/oauth2/authorization/dirigent" : null, localLoginEnabled);
    }

    @GetMapping("/csrf")
    public String getCsrfToken(CsrfToken csrfToken) {
        return csrfToken.getToken();
    }

    @GetMapping("/me")
    public AuthenticatedUserResponse getCurrentUser(Authentication authentication) {
        return new AuthenticatedUserResponse(authentication.getName(), authentication instanceof BearerTokenAuthentication);
    }

    @GetMapping("/tokens")
    @Secured({"ROLE_ADMIN", "SCOPE_system:read"})
    public List<MachineTokenSummary> listTokens() {
        return tokenService.list();
    }

    @PostMapping("/tokens")
    @Secured({"ROLE_ADMIN", "SCOPE_system:write"})
    public MachineTokenCreatedResponse createToken(@RequestBody MachineTokenCreateRequest request,
                                                   Authentication authentication) {
        try {
            if (!hasAdministratorRole(authentication) && !heldPermissions(authentication).containsAll(
                    request == null || request.permissions() == null ? Set.of() : request.permissions())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            }
            return tokenService.create(request, authentication.getName());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    @DeleteMapping("/tokens/{id}")
    @Secured({"ROLE_ADMIN", "SCOPE_system:write"})
    public void revokeToken(@PathVariable long id) {
        try {
            tokenService.revoke(id);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, exception.getMessage());
        }
    }

    private static boolean hasAdministratorRole(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }

    private static Set<String> heldPermissions(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("SCOPE_"))
                .map(authority -> authority.substring("SCOPE_".length()))
                .collect(Collectors.toUnmodifiableSet());
    }
}