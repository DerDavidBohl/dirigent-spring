package org.davidbohl.dirigent.auth.token.api;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.davidbohl.dirigent.auth.token.MachineTokenService;
import org.davidbohl.dirigent.auth.token.dto.MachineTokenCreateRequest;
import org.davidbohl.dirigent.auth.token.dto.MachineTokenCreatedResponse;
import org.davidbohl.dirigent.auth.token.dto.MachineTokenSummary;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.core.Authentication;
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
public class MachineTokenController {
    private final MachineTokenService tokenService;

    public MachineTokenController(MachineTokenService tokenService) {
        this.tokenService = tokenService;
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
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority.startsWith("SCOPE_"))
                .map(authority -> authority.substring("SCOPE_".length()))
                .collect(Collectors.toUnmodifiableSet());
    }
}