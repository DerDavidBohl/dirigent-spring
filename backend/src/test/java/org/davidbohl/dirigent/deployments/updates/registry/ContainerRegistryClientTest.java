package org.davidbohl.dirigent.deployments.updates.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.davidbohl.dirigent.deployments.updates.discovery.model.DockerImageReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ContainerRegistryClientTest {

    @Test
    void obtainsBearerTokenAndManifestOnlyFromTrustedRegistryOrigin() {
        RestClient.Builder restClientBuilder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
        server.expect(requestTo("https://registry.example/v2/"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Basic dXNlcjp0b2tlbg=="))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .header("WWW-Authenticate", "Bearer realm=\"https://registry.example/token\",service=\"registry.example\""));
        server.expect(requestTo("https://registry.example/token?service=registry.example&scope=repository:team/app:pull"))
                .andExpect(queryParam("service", "registry.example"))
                .andExpect(queryParam("scope", "repository:team/app:pull"))
                .andExpect(header("Authorization", "Basic dXNlcjp0b2tlbg=="))
                .andRespond(withSuccess("{\"token\":\"pull-token\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://registry.example/v2/team/app/manifests/latest"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer pull-token"))
                .andRespond(withSuccess("{\"config\":{\"digest\":\"sha256:current\"}}", MediaType.APPLICATION_JSON));

        ContainerRegistryClient client = new ContainerRegistryClient(properties(), restClientBuilder.build());
        String digest = client.getRegistryDigest(
                new DockerImageReference("https://registry.example/v2", "team/app", "latest"));

        assertEquals("sha256:current", digest);
        server.verify();
    }

    @Test
    void rejectsBearerRealmOutsideRegistryTrustBoundary() {
        RestClient.Builder restClientBuilder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
        server.expect(requestTo("https://registry.example/v2/"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .header("WWW-Authenticate", "Bearer realm=\"https://attacker.example/token\",service=\"registry.example\""));

        ContainerRegistryClient client = new ContainerRegistryClient(properties(), restClientBuilder.build());

        assertThrows(IllegalArgumentException.class, () -> client.getRegistryDigest(
                new DockerImageReference("https://registry.example/v2", "team/app", "latest")));
        server.verify();
    }

    @Test
    void readsOciVersionFromAuthenticatedConfigBlob() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://registry.example/v2/"))
                .andRespond(withSuccess());
        server.expect(requestTo("https://registry.example/v2/team/app/blobs/sha256:abc"))
                .andExpect(header("Authorization", "Basic dXNlcjp0b2tlbg=="))
                .andRespond(withSuccess("{\"config\":{\"Labels\":{\"org.opencontainers.image.version\":\"2.4.0\"}}}", MediaType.APPLICATION_JSON));

        ContainerRegistryClient client = new ContainerRegistryClient(properties(), builder.build());
        assertEquals("2.4.0", client.getImageVersion(
                new DockerImageReference("https://registry.example/v2", "team/app", "latest"), "sha256:abc"));
        server.verify();
    }

    @Test
    void returnsNoVersionWhenConfigBlobIsUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://registry.example/v2/")).andRespond(withSuccess());
        server.expect(requestTo("https://registry.example/v2/team/app/blobs/sha256:abc"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        ContainerRegistryClient client = new ContainerRegistryClient(properties(), builder.build());
        org.junit.jupiter.api.Assertions.assertNull(client.getImageVersion(
                new DockerImageReference("https://registry.example/v2", "team/app", "latest"), "sha256:abc"));
        server.verify();
    }

    private static RegistryAuthProperties properties() {
        RegistryAuthProperties.Registry registry = new RegistryAuthProperties.Registry();
        registry.setHost("registry.example");
        registry.setUsername("user");
        registry.setPassword("token");
        RegistryAuthProperties properties = new RegistryAuthProperties();
        properties.setRegistries(List.of(registry));
        return properties;
    }
}