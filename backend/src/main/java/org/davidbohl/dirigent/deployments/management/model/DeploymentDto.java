package org.davidbohl.dirigent.deployments.management.model;

import org.davidbohl.dirigent.deployments.state.DeploymentStatus;

public record DeploymentDto(String name,
                            String source,
                            int order, DeploymentStatus state, String message) {
}
