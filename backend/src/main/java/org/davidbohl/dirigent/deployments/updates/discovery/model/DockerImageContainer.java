package org.davidbohl.dirigent.deployments.updates.discovery.model;

public record DockerImageContainer(String service, String image, String imageId) {
}