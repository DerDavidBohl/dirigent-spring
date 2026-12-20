package org.davidbohl.dirigent.deployments.updates.registry;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.davidbohl.dirigent.deployments.updates.discovery.model.DockerImageReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.util.UriUtils;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class ContainerRegistryClient {

    private static final List<MediaType> MANIFEST_TYPES = List.of(
            MediaType.parseMediaType("application/vnd.docker.distribution.manifest.v2+json"),
            MediaType.parseMediaType("application/vnd.oci.image.manifest.v1+json"),
            MediaType.parseMediaType("application/vnd.docker.distribution.manifest.list.v2+json"),
            MediaType.parseMediaType("application/vnd.oci.image.index.v1+json"));
    private static final Pattern AUTH_ATTRIBUTE = Pattern.compile("([\\w-]+)=\"([^\"]*)\"");

    private final RegistryAuthProperties registryAuthProperties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public ContainerRegistryClient(RegistryAuthProperties registryAuthProperties) {
        this(registryAuthProperties, createRestClient());
    }

    ContainerRegistryClient(RegistryAuthProperties registryAuthProperties, RestClient restClient) {
        this.registryAuthProperties = registryAuthProperties;
        this.restClient = restClient;
        this.objectMapper = new ObjectMapper();
    }

    private static RestClient createRestClient() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(java.time.Duration.ofSeconds(5));
        requestFactory.setReadTimeout(java.time.Duration.ofSeconds(15));
        return RestClient.builder().requestFactory(requestFactory).build();
    }

    public String getRegistryDigest(DockerImageReference image) {
        URI endpoint = URI.create(image.registryEndpoint());
        if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null) {
            throw new IllegalArgumentException("Container registry must use HTTPS");
        }
        var credentials = registryAuthProperties.findByHost(endpoint.getAuthority());
        String authorization = getAuthorizationHeader(image, credentials.orElse(null));
        return getManifestConfigDigest(image, authorization);
    }

    public String getImageVersion(DockerImageReference image, String digest) {
        try {
            URI endpoint = URI.create(image.registryEndpoint());
            if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null) {
                throw new IllegalArgumentException("Container registry must use HTTPS");
            }
            var credentials = registryAuthProperties.findByHost(endpoint.getAuthority());
            String authorization = getAuthorizationHeader(image, credentials.orElse(null));
            String repository = java.util.Arrays.stream(image.repository().split("/"))
                    .map(part -> UriUtils.encodePathSegment(part, StandardCharsets.UTF_8))
                    .collect(java.util.stream.Collectors.joining("/"));
            String url = image.registryEndpoint() + "/" + repository + "/blobs/"
                    + UriUtils.encodePathSegment(digest, StandardCharsets.UTF_8);
            String body = restClient.get().uri(url).headers(headers -> {
                if (authorization != null) {
                    headers.set(HttpHeaders.AUTHORIZATION, authorization);
                }
            }).retrieve().body(String.class);
            JsonNode version = objectMapper.readTree(body).path("config").path("Labels")
                    .path("org.opencontainers.image.version");
            return version.isTextual() && !version.asText().isBlank() ? version.asText() : null;
        } catch (Exception exception) {
            log.debug("Could not read image version label for {}", image.repository());
            return null;
        }
    }

    private String getAuthorizationHeader(DockerImageReference image, RegistryAuthProperties.Registry credentials) {
        HttpHeaders headers = new HttpHeaders();
        if (credentials != null) {
            headers.setBasicAuth(credentials.getUsername(), credentials.getPassword());
        }
        try {
                restClient.get().uri(image.registryEndpoint() + "/")
                    .headers(requestHeaders -> requestHeaders.addAll(headers))
                    .retrieve().body(String.class);
        } catch (HttpClientErrorException.Unauthorized exception) {
            String challenge = exception.getResponseHeaders() == null
                    ? null
                    : exception.getResponseHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE);
            if (challenge == null) {
                throw exception;
            }
            if (challenge.toLowerCase(Locale.ROOT).startsWith("basic")) {
                if (credentials == null) {
                    throw exception;
                }
                return basicAuthorization(credentials);
            }
            if (challenge.toLowerCase(Locale.ROOT).startsWith("bearer")) {
                return getBearerAuthorization(image, challenge, credentials);
            }
            throw exception;
        }
        return credentials == null ? null : basicAuthorization(credentials);
    }

    private String getBearerAuthorization(DockerImageReference image, String challenge,
            RegistryAuthProperties.Registry credentials) {
        Map<String, String> attributes = parseAuthAttributes(challenge);
        String realm = attributes.get("realm");
        validateBearerRealm(image, realm);
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(realm);
        if (attributes.containsKey("service")) {
            builder.queryParam("service", attributes.get("service"));
        }
        builder.queryParam("scope", "repository:" + image.repository() + ":pull");
        HttpHeaders headers = new HttpHeaders();
        if (credentials != null) {
            headers.setBasicAuth(credentials.getUsername(), credentials.getPassword());
        }
        String body = restClient.get().uri(builder.build().encode().toUri())
            .headers(requestHeaders -> requestHeaders.addAll(headers))
            .retrieve().body(String.class);
        try {
            JsonNode tokenResponse = objectMapper.readTree(body);
            JsonNode token = tokenResponse.hasNonNull("token")
                    ? tokenResponse.get("token")
                    : tokenResponse.get("access_token");
            if (token == null || token.asText().isBlank()) {
                throw new IllegalArgumentException("Registry bearer response did not contain a token");
            }
            return "Bearer " + token.asText();
        } catch (Exception exception) {
            throw new IllegalArgumentException("Could not read registry bearer response", exception);
        }
    }

    private String getManifestConfigDigest(DockerImageReference image, String authorization) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(MANIFEST_TYPES);
        if (authorization != null) {
            headers.set(HttpHeaders.AUTHORIZATION, authorization);
        }
        String manifestUrl = manifestUrl(image, image.reference());
        String body = restClient.get().uri(manifestUrl)
            .headers(requestHeaders -> requestHeaders.addAll(headers))
            .retrieve().body(String.class);
        try {
            JsonNode manifest = objectMapper.readTree(body);
            if (manifest.has("manifests")) {
                String platformDigest = selectPlatformDigest(manifest.get("manifests"));
                if (platformDigest == null) {
                    throw new IllegalArgumentException("Registry manifest has no entry for this platform");
                }
                return getManifestConfigDigest(
                        new DockerImageReference(image.registryEndpoint(), image.repository(), platformDigest),
                        authorization);
            }
            JsonNode configDigest = manifest.path("config").path("digest");
            if (configDigest.isMissingNode() || configDigest.asText().isBlank()) {
                throw new IllegalArgumentException("Registry manifest did not contain an image config digest");
            }
            return configDigest.asText();
        } catch (Exception exception) {
            log.debug("Could not read registry manifest for {}/{}", image.repository(), image.reference());
            throw new IllegalArgumentException("Could not read container registry manifest", exception);
        }
    }

    private static String manifestUrl(DockerImageReference image, String reference) {
        String repository = java.util.Arrays.stream(image.repository().split("/"))
                .map(part -> UriUtils.encodePathSegment(part, StandardCharsets.UTF_8))
                .collect(java.util.stream.Collectors.joining("/"));
        String encodedReference = UriUtils.encodePathSegment(reference, StandardCharsets.UTF_8);
        return image.registryEndpoint() + "/" + repository + "/manifests/" + encodedReference;
    }

    private static String selectPlatformDigest(JsonNode manifests) {
        String operatingSystem = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")
                ? "linux"
                : System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String architecture = normalizeArchitecture(System.getProperty("os.arch", ""));
        for (JsonNode candidate : manifests) {
            JsonNode platform = candidate.path("platform");
            if (operatingSystem.equalsIgnoreCase(platform.path("os").asText())
                    && architecture.equals(normalizeArchitecture(platform.path("architecture").asText()))) {
                return candidate.path("digest").asText(null);
            }
        }
        return null;
    }

    private static String normalizeArchitecture(String architecture) {
        return switch (architecture.toLowerCase(Locale.ROOT)) {
            case "x86_64", "x64" -> "amd64";
            case "aarch64" -> "arm64";
            default -> architecture.toLowerCase(Locale.ROOT);
        };
    }

    private static String basicAuthorization(RegistryAuthProperties.Registry credentials) {
        String raw = credentials.getUsername() + ":" + credentials.getPassword();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static void validateBearerRealm(DockerImageReference image, String realm) {
        URI registry = URI.create(image.registryEndpoint());
        URI authentication;
        try {
            authentication = URI.create(realm);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Registry bearer challenge has an invalid realm");
        }
        boolean sameOrigin = authentication.isAbsolute()
                && "https".equalsIgnoreCase(authentication.getScheme())
                && registry.getHost().equalsIgnoreCase(authentication.getHost())
                && effectivePort(registry) == effectivePort(authentication);
        boolean dockerHubAuth = "registry-1.docker.io".equalsIgnoreCase(registry.getHost())
                && "auth.docker.io".equalsIgnoreCase(authentication.getHost())
                && effectivePort(authentication) == 443;
        if (!sameOrigin && !dockerHubAuth) {
            throw new IllegalArgumentException("Registry bearer realm is outside the configured registry trust boundary");
        }
    }

    private static int effectivePort(URI uri) {
        return uri.getPort() < 0 ? 443 : uri.getPort();
    }

    private static Map<String, String> parseAuthAttributes(String header) {
        Map<String, String> values = new HashMap<>();
        Matcher matcher = AUTH_ATTRIBUTE.matcher(header);
        while (matcher.find()) {
            values.put(matcher.group(1), matcher.group(2));
        }
        return values;
    }
}