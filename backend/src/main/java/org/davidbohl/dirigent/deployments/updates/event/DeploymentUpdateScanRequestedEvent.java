package org.davidbohl.dirigent.deployments.updates.event;

import org.springframework.context.ApplicationEvent;

public class DeploymentUpdateScanRequestedEvent extends ApplicationEvent {

    private static final long serialVersionUID = 1L;

    public DeploymentUpdateScanRequestedEvent(Object source) {
        super(source);
    }
}
