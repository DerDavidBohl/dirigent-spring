package org.davidbohl.dirigent.deployments.updates.model;

public record DockerImageContainer(String service, String image, String imageId) {
}