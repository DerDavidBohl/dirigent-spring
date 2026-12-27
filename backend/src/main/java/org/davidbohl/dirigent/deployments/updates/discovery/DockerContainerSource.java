package org.davidbohl.dirigent.deployments.updates.discovery;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.updates.discovery.model.DockerImageContainer;
import org.springframework.stereotype.Component;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.InspectImageResponse;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient;
import com.github.dockerjava.transport.DockerHttpClient;

@Component
public class DockerContainerSource {

    public List<DockerImageContainer> findContainers(Deployment deployment) {
        DockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder().build();
        DockerHttpClient httpClient = new ApacheDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .maxConnections(20)
                .connectionTimeout(Duration.ofSeconds(10))
                .responseTimeout(Duration.ofSeconds(30))
                .build();
        DockerClient dockerClient = DockerClientImpl.getInstance(config, httpClient);
        try {
                List<Container> containers = dockerClient.listContainersCmd()
                    .withShowAll(true)
                    .withLabelFilter(List.of("com.docker.compose.project=" + deployment.name()))
                    .exec();
                List<DockerImageContainer> images = new ArrayList<>();
                for (Container container : containers) {
                Optional<DockerImageContainer> image = toImageContainer(dockerClient, container);
                image.ifPresent(images::add);
                }
                return List.copyOf(images);
        } finally {
            try {
                dockerClient.close();
            } catch (IOException exception) {
                throw new IllegalStateException("Could not close Docker client", exception);
            }
        }
    }

    private Optional<DockerImageContainer> toImageContainer(DockerClient dockerClient, Container container) {
        Map<String, String> labels = container.getLabels();
        if (labels == null || labels.get("com.docker.compose.service") == null) {
            return Optional.empty();
        }
        String image = container.getImage();
        if (image == null || image.matches("sha256:[0-9a-fA-F]{64}")) {
            image = configuredImage(dockerClient, container.getId());
            if (image == null) {
                InspectImageResponse inspect = dockerClient.inspectImageCmd(container.getImageId()).exec();
                image = firstReference(inspect.getRepoTags(), inspect.getRepoDigests());
            }
        }
        if (image == null || image.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new DockerImageContainer(
                labels.get("com.docker.compose.service"), image, container.getImageId()));
    }

    // Once the tag has moved to a newer pulled image, Docker reports the old image ID instead of the
    // tag. The container's configured image still carries the tag, so the pending update stays visible.
    private static String configuredImage(DockerClient dockerClient, String containerId) {
        var config = dockerClient.inspectContainerCmd(containerId).exec().getConfig();
        String configured = config == null ? null : config.getImage();
        return configured == null || configured.isBlank() || configured.matches("sha256:[0-9a-fA-F]{64}")
                ? null
                : configured;
    }

    private static String firstReference(List<String> tags, List<String> digests) {
        if (tags != null && !tags.isEmpty()) {
            return tags.get(0);
        }
        return digests != null && !digests.isEmpty() ? digests.get(0) : null;
    }
}