package org.davidbohl.dirigent.auth.api;

import org.davidbohl.dirigent.auth.api.dto.AuthOptionsResponse;
import org.davidbohl.dirigent.auth.api.dto.AuthenticatedUserResponse;
import org.davidbohl.dirigent.auth.oidc.OidcClientProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final boolean oidcEnabled;
    private final boolean localLoginEnabled;

    public AuthController(OidcClientProperties oidcClientProperties,
                          @Value("${dirigent.auth.local-login-enabled:true}") boolean localLoginEnabled) {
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

}