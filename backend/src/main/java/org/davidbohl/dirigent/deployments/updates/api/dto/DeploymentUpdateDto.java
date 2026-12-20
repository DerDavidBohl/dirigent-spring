package org.davidbohl.dirigent.deployments.updates.api.dto;

public record DeploymentUpdateDto(
        String deploymentName,
        String service,
        String image,
        boolean isRunning,
        String status,
                String message,
                String digest,
                String version) {
        public DeploymentUpdateDto(String deploymentName, String service, String image, boolean isRunning,
                        String status, String message) {
                this(deploymentName, service, image, isRunning, status, message, null, null);
        }
}