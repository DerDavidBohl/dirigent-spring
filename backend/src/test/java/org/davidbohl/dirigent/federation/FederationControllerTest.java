package org.davidbohl.dirigent.federation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.slf4j.LoggerFactory;

class FederationControllerTest {

    @Test
    void remoteAuthorizationFailureDoesNotBecomeHubUnauthorizedResponse() throws Exception {
        FederationService service = mock(FederationService.class);
        when(service.forward("office", HttpMethod.GET, "/api/v1/secrets", null, null))
                .thenReturn(new FederationRemoteClient.RemoteResponse(HttpStatus.UNAUTHORIZED.value(), ""));

        var response = new FederationController(service).getSecrets("office");

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals("{\"error\":\"Remote instance authorization failed\"}", response.getBody());
    }

    @Test
    void secretWriteAuditAndFailureResponseDoNotExposeSecretOrToken() throws Exception {
        String secretValue = "sensitive-secret-value";
        String token = "sensitive-machine-token";
        FederationService service = mock(FederationService.class);
        when(service.forward("office", HttpMethod.PUT, "/api/v1/secrets/database-password",
                "restartDeployments=false", java.util.Map.of("value", secretValue)))
            .thenReturn(new FederationRemoteClient.RemoteResponse(HttpStatus.BAD_GATEWAY.value(), ""));
        Logger logger = (Logger) LoggerFactory.getLogger(FederationController.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("operator", token));
        try {
            FederationController controller = new FederationController(service);

            var response = controller.saveSecret("office", "database-password", false,
                    java.util.Map.of("value", secretValue));

            assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
            assertFalse(String.valueOf(response.getBody()).contains(secretValue));
            assertFalse(String.valueOf(response.getBody()).contains(token));
            String auditEvents = appender.list.stream().map(event -> String.valueOf(event.getFormattedMessage()))
                    .reduce("", (left, right) -> left + "\n" + right);
            assertFalse(auditEvents.contains(secretValue));
            assertFalse(auditEvents.contains(token));
            assertEquals(1, appender.list.size());
        } finally {
            SecurityContextHolder.clearContext();
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void forwardsUpgradeStatusAndSecretAcknowledgementToSelectedRemote() throws Exception {
        FederationService service = mock(FederationService.class);
        when(service.forward("office", HttpMethod.GET,
                "/api/v1/system-information/upgrade-status", null, null))
                .thenReturn(new FederationRemoteClient.RemoteResponse(200,
                        "{\"backupPresent\":true,\"legacyEncryptionKeyConfigured\":true}"));
        when(service.forward("office", HttpMethod.POST,
            "/api/v1/system-information/upgrade-status/acknowledge-secret-verification", null, null))
                .thenReturn(new FederationRemoteClient.RemoteResponse(200, ""));

        FederationController controller = new FederationController(service);

        assertEquals(200, controller.getUpgradeStatus("office").getStatusCode().value());
        assertEquals(200, controller.acknowledgeSecretVerification("office").getStatusCode().value());
    }

        @Test
        void forwardsImageUpdateReadsAndWritesToSelectedRemote() throws Exception {
        var update = java.util.Map.of("deploymentName", "api", "service", "web", "image", "example/app:latest");
        FederationService service = mock(FederationService.class);
        when(service.forward("office", HttpMethod.GET, "/api/v1/deployment-updates", null, null))
            .thenReturn(new FederationRemoteClient.RemoteResponse(200, "[]"));
        when(service.forward("office", HttpMethod.GET, "/api/v1/deployment-updates/check/status", null, null))
            .thenReturn(new FederationRemoteClient.RemoteResponse(200, "{\"running\":true}"));
        when(service.forward("office", HttpMethod.POST, "/api/v1/deployment-updates/check", null, null))
            .thenReturn(new FederationRemoteClient.RemoteResponse(202, "{\"running\":true}"));
        when(service.forward("office", HttpMethod.POST, "/api/v1/deployment-updates/run", null, update))
            .thenReturn(new FederationRemoteClient.RemoteResponse(204, ""));

        FederationController controller = new FederationController(service);

        assertEquals("[]", controller.getDeploymentUpdates("office").getBody());
        assertEquals("{\"running\":true}", controller.getDeploymentUpdateCheckStatus("office").getBody());
        assertEquals(202, controller.checkDeploymentUpdates("office").getStatusCode().value());
        assertEquals(204, controller.applyDeploymentUpdate("office", update).getStatusCode().value());
        verify(service).forward("office", HttpMethod.POST, "/api/v1/deployment-updates/run", null, update);
        }

    @Test
    void forwardsTokenOperationsWithoutLoggingIssuedCredentials() throws Exception {
        FederationService service = mock(FederationService.class);
        var request = java.util.Map.of("name", "ci", "permissions", java.util.List.of("system:read"));
        when(service.forward("office", HttpMethod.GET, "/api/v1/auth/tokens", null, null))
                .thenReturn(new FederationRemoteClient.RemoteResponse(200, "[]"));
        when(service.forward("office", HttpMethod.POST, "/api/v1/auth/tokens", null, request))
                .thenReturn(new FederationRemoteClient.RemoteResponse(200, "{\"token\":\"dgt_sensitive\"}"));
        when(service.forward("office", HttpMethod.DELETE, "/api/v1/auth/tokens/42", null, null))
                .thenReturn(new FederationRemoteClient.RemoteResponse(200, ""));
        Logger logger = (Logger) LoggerFactory.getLogger(FederationController.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            FederationController controller = new FederationController(service);
            assertEquals("[]", controller.getTokens("office").getBody());
            assertEquals("{\"token\":\"dgt_sensitive\"}", controller.createToken("office", request).getBody());
            assertEquals(200, controller.revokeToken("office", 42).getStatusCode().value());
            assertEquals(2, appender.list.size());
            assertFalse(appender.list.stream().anyMatch(event -> event.getFormattedMessage().contains("dgt_sensitive")));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}