package org.davidbohl.dirigent.auth;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.davidbohl.dirigent.auth.account.LocalAccountUserDetailsService;
import org.davidbohl.dirigent.auth.api.AuthController;
import org.davidbohl.dirigent.auth.login.LoginAttemptRateLimiter;
import org.davidbohl.dirigent.auth.oidc.AuthenticatedOidcUserService;
import org.davidbohl.dirigent.auth.security.SecurityConfiguration;
import org.davidbohl.dirigent.auth.token.MachineTokenIntrospector;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.security.oauth2.server.resource.introspection.OAuth2IntrospectionAuthenticatedPrincipal;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = AuthController.class, properties = "spring.datasource.url=")
@Import(SecurityConfiguration.class)
@ContextConfiguration(initializers = LocalLoginDisabledTest.EnvironmentInitializer.class)
class LocalLoginDisabledTest {
    static class EnvironmentInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.getEnvironment().getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                    "testEnvironment", Map.of("DIRIGENT_AUTH_LOCAL_LOGIN_ENABLED", "false")));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MachineTokenIntrospector tokenIntrospector;
    @MockitoBean
    private AuthenticatedOidcUserService oidcUserService;
    @MockitoBean
    private LocalAccountUserDetailsService localAccountUserDetailsService;
    @MockitoBean
    private LoginAttemptRateLimiter loginAttemptRateLimiter;

    @Test
    void deniesPasswordAuthenticationAndReportsDisabled() throws Exception {
        mockMvc.perform(get("/api/v1/auth/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.localLoginEnabled").value(false));

        mockMvc.perform(post("/api/v1/auth/login")
                        .param("username", "operator")
                        .param("password", "long-enough-password")
                        .with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(localAccountUserDetailsService);
    }

    @Test
        void doesNotDisableOidcSessionsOrMachineTokens() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").with(oidcLogin()))
            .andExpect(status().isOk());

        when(tokenIntrospector.introspect("machine-token")).thenReturn(
            new OAuth2IntrospectionAuthenticatedPrincipal("automation", Map.of("sub", "automation"), List.of()));
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer machine-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.apiToken").value(true));
    }
}