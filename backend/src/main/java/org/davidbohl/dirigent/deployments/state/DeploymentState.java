package org.davidbohl.dirigent.deployments.state;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class DeploymentState {
    private final String name;
    private final DeploymentStatus state;
    private final String message;
}