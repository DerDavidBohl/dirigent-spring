package org.davidbohl.dirigent.deployments.management.event;

import org.davidbohl.dirigent.deployments.state.DeploymentStatus;

import lombok.Getter;

import org.springframework.context.ApplicationEvent;

@Getter
public class DeploymentStateEvent extends ApplicationEvent {

    final String deploymentName;
    final DeploymentStatus state;
    final String context;

    public DeploymentStateEvent(Object source, String deploymentName, DeploymentStatus state, String context) {
        super(source);
        this.deploymentName = deploymentName;
        this.state = state;
        this.context = context;
    }

}
