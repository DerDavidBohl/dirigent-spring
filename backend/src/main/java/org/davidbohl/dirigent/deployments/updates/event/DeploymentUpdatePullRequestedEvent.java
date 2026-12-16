package org.davidbohl.dirigent.deployments.updates.event;

import java.util.UUID;

import org.springframework.context.ApplicationEvent;

public class DeploymentUpdatePullRequestedEvent extends ApplicationEvent {

	private static final long serialVersionUID = 1L;
	private final UUID updateId;

	public DeploymentUpdatePullRequestedEvent(Object source, UUID updateId) {
		super(source);
		this.updateId = updateId;
	}

	public UUID updateId() {
		return updateId;
	}
}
