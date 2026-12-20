package org.davidbohl.dirigent.auth;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.Cookie;

import org.davidbohl.dirigent.auth.account.LocalAccountUserDetailsService;
import org.davidbohl.dirigent.auth.api.AuthController;
import org.davidbohl.dirigent.auth.login.LoginAttemptRateLimiter;
import org.davidbohl.dirigent.auth.token.dto.MachineTokenCreatedResponse;
import org.davidbohl.dirigent.auth.token.dto.MachineTokenSummary;
import org.davidbohl.dirigent.auth.oidc.AuthenticatedOidcUserService;
import org.davidbohl.dirigent.auth.security.SecurityConfiguration;
import org.davidbohl.dirigent.auth.token.MachineTokenIntrospector;
import org.davidbohl.dirigent.auth.token.MachineTokenService;
import org.davidbohl.dirigent.auth.token.api.MachineTokenController;

import org.davidbohl.dirigent.deployments.management.GiteaDeploymentsController;
import org.davidbohl.dirigent.deployments.updates.api.DeploymentUpdateController;
import org.davidbohl.dirigent.deployments.updates.application.DeploymentUpdateService;
import org.davidbohl.dirigent.deployments.updates.api.dto.DeploymentUpdateCheckStatus;
import org.davidbohl.dirigent.federation.FederationController;
import org.davidbohl.dirigent.federation.FederationService;
import org.davidbohl.dirigent.federation.FederatedInstance;
import org.davidbohl.dirigent.system.api.UpgradeStatusController;
import org.springframework.context.ApplicationEventPublisher;
import org.davidbohl.dirigent.secrets.SecretController;
import org.davidbohl.dirigent.secrets.SecretService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.introspection.OAuth2IntrospectionAuthenticatedPrincipal;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {AuthController.class, MachineTokenController.class, SecretController.class, GiteaDeploymentsController.class,
        FederationController.class, UpgradeStatusController.class, DeploymentUpdateController.class},
        properties = "spring.datasource.url=")
@Import(SecurityConfiguration.class)
class SecurityAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

        @Autowired
        private PasswordEncoder passwordEncoder;

    @MockitoBean
    private MachineTokenService tokenService;

    @MockitoBean
    private MachineTokenIntrospector tokenIntrospector;

    @MockitoBean
        private AuthenticatedOidcUserService oidcUserService;

        @MockitoBean
        private LocalAccountUserDetailsService localAccountUserDetailsService;

        @MockitoBean
        private LoginAttemptRateLimiter loginAttemptRateLimiter;

        @MockitoBean
        private SecretService secretService;

        @MockitoBean
        private ApplicationEventPublisher applicationEventPublisher;

        @MockitoBean
        private FederationService federationService;

        @MockitoBean
        private DeploymentUpdateService deploymentUpdateService;

    @Test
    void rejectsAnonymousApiRequests() throws Exception {
        mockMvc.perform(get("/api/v1/deployments"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void federationRequiresAuthenticatedAdministrator() throws Exception {
        when(federationService.getInstances()).thenReturn(List.of(
                new FederatedInstance("local", "Local", "4.0.0-SNAPSHOT", true, List.of(), "")));

        mockMvc.perform(get("/api/v1/federation/instances"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/federation/instances")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("operator").roles("ADMIN")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/federation/instances")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("viewer")))
                .andExpect(status().isForbidden());
    }

    @Test
    void federatedAcknowledgementRequiresAdminSessionAndCsrf() throws Exception {
        when(federationService.forward("office", org.springframework.http.HttpMethod.POST,
                "/api/v1/system-information/upgrade-status/acknowledge-secret-verification", null, null))
                .thenReturn(new org.davidbohl.dirigent.federation.FederationRemoteClient.RemoteResponse(200, ""));

        mockMvc.perform(post("/api/v1/federation/instances/office/system-information/upgrade-status/"
                        + "acknowledge-secret-verification")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/federation/instances/office/system-information/upgrade-status/"
                        + "acknowledge-secret-verification")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("operator").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    @Test
    void federatedTokenManagementRequiresAdministratorAndCsrf() throws Exception {
        when(federationService.forward("office", org.springframework.http.HttpMethod.GET,
                "/api/v1/auth/tokens", null, null))
                .thenReturn(new org.davidbohl.dirigent.federation.FederationRemoteClient.RemoteResponse(200, "[]"));
        mockMvc.perform(get("/api/v1/federation/instances/office/auth/tokens"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/federation/instances/office/auth/tokens")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("viewer")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/federation/instances/office/auth/tokens")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("operator").roles("ADMIN")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/federation/instances/office/auth/tokens")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("operator").roles("ADMIN"))
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void authenticatesLocalAccountsThroughSpringFormLogin() throws Exception {
        mockMvc.perform(get("/api/v1/auth/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.localLoginEnabled").value(true));
        when(localAccountUserDetailsService.loadUserByUsername("operator"))
                .thenReturn(User.withUsername("operator")
                        .password(passwordEncoder.encode("long-enough-password"))
                        .roles("ADMIN")
                        .build());

        mockMvc.perform(post("/api/v1/auth/login")
                        .param("username", "operator")
                        .param("password", "long-enough-password")
                        .with(csrf()))
                .andExpect(status().isNoContent());
    }

        @Test
        void rateLimitsBlockedLoginPeerAndAccount() throws Exception {
                when(loginAttemptRateLimiter.isBlocked("127.0.0.1", "operator")).thenReturn(true);
                when(loginAttemptRateLimiter.retryAfterSeconds()).thenReturn(900L);

                mockMvc.perform(post("/api/v1/auth/login")
                                                .param("username", "operator")
                                                .param("password", "attempted-password")
                                                .with(csrf()))
                                .andExpect(status().isTooManyRequests())
                                .andExpect(header().string("Retry-After", "900"));
        }

    @Test
    void permitsMachineTokenOnlyForItsGrantedScope() throws Exception {
        when(tokenIntrospector.introspect("deployments-token")).thenReturn(principal("deployments:read"));
                when(tokenIntrospector.introspect("secrets-token")).thenReturn(principal("secrets:read"));
                when(tokenIntrospector.introspect("webhooks-token")).thenReturn(principal("webhooks:trigger"));
                when(secretService.getAllSecretsWithoutValues()).thenReturn(new ArrayList<>());

        mockMvc.perform(get("/api/v1/deployments")
                        .header("Authorization", "Bearer deployments-token"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/secrets")
                        .header("Authorization", "Bearer deployments-token"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/secrets")
                        .header("Authorization", "Bearer secrets-token"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/tokens")
                        .header("Authorization", "Bearer secrets-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void updateRoutesRequireDedicatedReadAndWriteScopes() throws Exception {
        when(deploymentUpdateService.getDeploymentUpdates()).thenReturn(List.of());
                when(deploymentUpdateService.getCheckStatus()).thenReturn(new DeploymentUpdateCheckStatus(true));
                when(deploymentUpdateService.requestScan()).thenReturn(true);

        mockMvc.perform(get("/api/v1/deployment-updates")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("reader").authorities(new SimpleGrantedAuthority("SCOPE_updates:read"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/deployment-updates")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("reader").authorities(new SimpleGrantedAuthority("SCOPE_deployments:read"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/deployment-updates/check/status")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("reader").authorities(new SimpleGrantedAuthority("SCOPE_updates:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.running").value(true));

        mockMvc.perform(post("/api/v1/deployment-updates/check")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("writer").authorities(new SimpleGrantedAuthority("SCOPE_updates:write")))
                        .with(csrf()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.running").value(true));

        mockMvc.perform(post("/api/v1/deployment-updates/check")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("reader").authorities(new SimpleGrantedAuthority("SCOPE_updates:read")))
                        .with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void permitsGiteaWebhookOnlyForDedicatedWebhookScope() throws Exception {
                when(tokenIntrospector.introspect("deployments-token")).thenReturn(principal("deployments:write"));
                when(tokenIntrospector.introspect("webhooks-token")).thenReturn(principal("webhooks:trigger"));
        String payload = """
                {"ref":"refs/heads/main","repository":{"clone_url":"https://git.example/repo.git","ssh_url":""}}
                """;

        mockMvc.perform(post("/api/v1/gitea")
                        .with(csrf())
                        .contentType("application/json")
                        .content(payload))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/gitea")
                        .header("Authorization", "Bearer deployments-token")
                        .contentType("application/json")
                        .content(payload))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/gitea")
                        .header("Authorization", "Bearer webhooks-token")
                        .contentType("application/json")
                        .content(payload))
                .andExpect(status().isOk());
    }

    @Test
    void requiresSeparateSystemReadAndWriteScopesForUpgradeStatus() throws Exception {
        when(tokenIntrospector.introspect("system-read-token")).thenReturn(principal("system:read"));
        when(tokenIntrospector.introspect("system-write-token")).thenReturn(principal("system:write"));

        mockMvc.perform(get("/api/v1/system-information/upgrade-status")
                        .header("Authorization", "Bearer system-read-token"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/system-information/upgrade-status")
                        .header("Authorization", "Bearer system-write-token"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/system-information/upgrade-status/acknowledge-secret-verification")
                        .with(csrf())
                        .header("Authorization", "Bearer system-read-token"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/system-information/upgrade-status/acknowledge-secret-verification")
                        .with(csrf())
                        .header("Authorization", "Bearer system-write-token"))
                .andExpect(status().isOk());
    }

            @Test
            void systemReadListsTokenMetadataWithoutValues() throws Exception {
                when(tokenIntrospector.introspect("system-read-token")).thenReturn(principal("system:read"));
                when(tokenIntrospector.introspect("system-write-token")).thenReturn(principal("system:write"));
                when(tokenService.list()).thenReturn(List.of(new MachineTokenSummary(17L, "automation",
                        Set.of("deployments:read"), "operator", Instant.parse("2026-01-01T00:00:00Z"),
                        Instant.parse("2027-01-01T00:00:00Z"), null, null)));

                mockMvc.perform(get("/api/v1/auth/tokens")
                                .header("Authorization", "Bearer system-read-token"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$[0].name").value("automation"))
                        .andExpect(jsonPath("$[0].permissions[0]").value("deployments:read"))
                        .andExpect(jsonPath("$[0].token").doesNotExist());

                mockMvc.perform(get("/api/v1/auth/tokens")
                                .header("Authorization", "Bearer system-write-token"))
                        .andExpect(status().isForbidden());
            }

            @Test
            void systemWriteCreatesOnlyTokensWithScopesItAlreadyHolds() throws Exception {
                when(tokenIntrospector.introspect("system-write-token")).thenReturn(principal("system:write"));
                Instant expiresAt = Instant.now().plusSeconds(86_400);
                when(tokenService.create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
                        .thenReturn(new MachineTokenCreatedResponse(18L, "verification", "dgt_once",
                                Set.of("system:write"), Instant.now(), expiresAt));

                mockMvc.perform(post("/api/v1/auth/tokens")
                                .header("Authorization", "Bearer system-write-token")
                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"verification\",\"permissions\":[\"system:write\"],\"expiresAt\":\"" + expiresAt + "\"}"))
                        .andExpect(status().isOk());

                mockMvc.perform(post("/api/v1/auth/tokens")
                                .header("Authorization", "Bearer system-write-token")
                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"escalated\",\"permissions\":[\"secrets:write\"],\"expiresAt\":\"" + expiresAt + "\"}"))
                        .andExpect(status().isForbidden());

                org.mockito.Mockito.verify(tokenService, org.mockito.Mockito.times(1))
                        .create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
            }

            @Test
            void systemWriteCanRevokeAnyTokenButSystemReadCannot() throws Exception {
                when(tokenIntrospector.introspect("system-write-token")).thenReturn(principal("system:write"));
                when(tokenIntrospector.introspect("system-read-token")).thenReturn(principal("system:read"));

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                                "/api/v1/auth/tokens/991")
                                .header("Authorization", "Bearer system-write-token"))
                        .andExpect(status().isOk());

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                                "/api/v1/auth/tokens/992")
                                .header("Authorization", "Bearer system-read-token"))
                        .andExpect(status().isForbidden());

                org.mockito.Mockito.verify(tokenService).revoke(991L);
                org.mockito.Mockito.verify(tokenService, org.mockito.Mockito.never()).revoke(992L);
            }

    @Test
    void tokenAdministrationPreservesBadRequestAndNotFoundResponses() throws Exception {
        when(tokenIntrospector.introspect("system-write-token")).thenReturn(principal("system:write"));
        when(tokenService.create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
                .thenThrow(new IllegalArgumentException("invalid token"));
        org.mockito.Mockito.doThrow(new IllegalArgumentException("missing token")).when(tokenService).revoke(991L);

        mockMvc.perform(post("/api/v1/auth/tokens")
                        .header("Authorization", "Bearer system-write-token")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"invalid\",\"permissions\":[\"system:write\"]}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                        "/api/v1/auth/tokens/991")
                        .header("Authorization", "Bearer system-write-token"))
                .andExpect(status().isNotFound());
    }

    @Test
    void allowsOidcAdministratorToCreateTokensWithAngularCookieCsrfHeader() throws Exception {
        Cookie csrfCookie = mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
        Instant expiresAt = Instant.now().plusSeconds(86_400);
        when(tokenService.create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new MachineTokenCreatedResponse(1L, "Keycloak automation", "dgt_once",
                        Set.of("deployments:read"), Instant.now(), expiresAt));

        mockMvc.perform(post("/api/v1/auth/tokens")
                        .with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfCookie.getValue())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Keycloak automation\",\"permissions\":[\"deployments:read\"],\"expiresAt\":\"" + expiresAt + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void allowsOidcAdministratorToSignOutWithAngularCookieCsrfHeader() throws Exception {
        Cookie csrfCookie = mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("XSRF-TOKEN");

        mockMvc.perform(post("/api/v1/auth/logout")
                        .with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfCookie.getValue()))
                .andExpect(status().isNoContent());
    }

    @Test
    void requiresCsrfForSessionAuthenticatedMutations() throws Exception {
        mockMvc.perform(post("/api/v1/deployments/example/stop")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/deployments/example/stop")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("operator").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isNotFound());
    }

    private OAuth2IntrospectionAuthenticatedPrincipal principal(String... permissions) {
        List<GrantedAuthority> authorities = java.util.Arrays.stream(permissions)
                .<GrantedAuthority>map(permission -> new SimpleGrantedAuthority("SCOPE_" + permission))
                .toList();
        return new OAuth2IntrospectionAuthenticatedPrincipal("automation",
                Map.<String, Object>of("sub", "automation"), authorities);
    }
}