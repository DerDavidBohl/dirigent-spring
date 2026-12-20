package org.davidbohl.dirigent.deployments.management;

import org.davidbohl.dirigent.deployments.state.DeploymentStatus;

public record DeploymentOverview(String name, String source, int order, DeploymentStatus state, String message) {
}