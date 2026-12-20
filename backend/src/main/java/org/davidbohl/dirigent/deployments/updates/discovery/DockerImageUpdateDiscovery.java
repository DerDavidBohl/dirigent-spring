package org.davidbohl.dirigent.deployments.updates.discovery;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.updates.discovery.model.DockerImageContainer;
import org.davidbohl.dirigent.deployments.updates.discovery.model.DockerImageReference;
import org.davidbohl.dirigent.deployments.updates.registry.ContainerRegistryClient;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class DockerImageUpdateDiscovery {

    private final DockerContainerSource containerSource;
    private final ContainerRegistryClient registryClient;

    public DockerImageUpdateDiscovery(DockerContainerSource containerSource, ContainerRegistryClient registryClient) {
        this.containerSource = containerSource;
        this.registryClient = registryClient;
    }

    public ScanResult scan(Deployment deployment) {
        List<DockerImageContainer> containers;
        try {
            containers = containerSource.findContainers(deployment);
        } catch (RuntimeException exception) {
            log.warn("Could not list containers for deployment {}", deployment.name(), exception);
            return new ScanResult(List.of(), false);
        }

        Map<String, Candidate> candidates = new LinkedHashMap<>();
        boolean complete = true;
        for (DockerImageContainer container : containers) {
            var reference = DockerImageReference.parse(container.image());
            if (reference.isEmpty()) {
                complete = false;
                log.warn("Could not resolve image reference for deployment {} service {}",
                        deployment.name(), container.service());
                continue;
            }
            try {
                String registryConfigDigest = registryClient.getRegistryDigest(reference.get());
                if (!registryConfigDigest.equals(container.imageId())) {
                        Candidate candidate = new Candidate(deployment.name(), container.service(), container.image(),
                            registryConfigDigest, registryClient.getImageVersion(reference.get(), registryConfigDigest));
                    candidates.putIfAbsent(candidate.service() + "\n" + candidate.image(), candidate);
                }
            } catch (RuntimeException exception) {
                complete = false;
                log.warn("Could not check registry image for deployment {} service {}",
                        deployment.name(), container.service(), exception);
            }
        }
        return new ScanResult(new ArrayList<>(candidates.values()), complete);
    }

    public record Candidate(String deploymentName, String service, String image, String digest, String version) {
        public Candidate(String deploymentName, String service, String image) {
            this(deploymentName, service, image, null, null);
        }
    }

    public record ScanResult(List<Candidate> updates, boolean complete) {
    }
}