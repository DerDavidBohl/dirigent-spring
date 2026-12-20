package org.davidbohl.dirigent.deployments.updates.discovery.model;

import java.util.Optional;

public record DockerImageReference(String registryEndpoint, String repository, String reference) {

    public static Optional<DockerImageReference> parse(String image) {
        if (image == null || image.isBlank() || image.matches("sha256:[0-9a-fA-F]{64}")) {
            return Optional.empty();
        }

        String value = image.trim();
        int digestSeparator = value.indexOf('@');
        String nameAndTag = digestSeparator >= 0 ? value.substring(0, digestSeparator) : value;
        String reference = digestSeparator >= 0 ? value.substring(digestSeparator + 1) : null;

        int slash = nameAndTag.indexOf('/');
        String first = slash >= 0 ? nameAndTag.substring(0, slash) : "";
        boolean hasRegistry = slash >= 0
                && (first.contains(".") || first.contains(":") || first.equals("localhost"));
        String registry = hasRegistry ? first : "docker.io";
        String pathAndTag = hasRegistry ? nameAndTag.substring(slash + 1) : nameAndTag;
        if (pathAndTag.isBlank()) {
            return Optional.empty();
        }

        if (reference == null) {
            int tagSeparator = pathAndTag.lastIndexOf(':');
            if (tagSeparator > pathAndTag.lastIndexOf('/')) {
                reference = pathAndTag.substring(tagSeparator + 1);
                pathAndTag = pathAndTag.substring(0, tagSeparator);
            } else {
                reference = "latest";
            }
        }
        if (pathAndTag.isBlank() || reference.isBlank()) {
            return Optional.empty();
        }

        if (registry.equals("docker.io") && !pathAndTag.contains("/")) {
            pathAndTag = "library/" + pathAndTag;
        }
        String endpoint = registry.equals("docker.io")
                ? "https://registry-1.docker.io/v2"
                : "https://" + registry + "/v2";
        return Optional.of(new DockerImageReference(endpoint, pathAndTag, reference));
    }
}