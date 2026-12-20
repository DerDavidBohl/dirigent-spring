package org.davidbohl.dirigent.deployments.updates.persistence.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity(name = "deployment_update")
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
public class DeploymentUpdateEntity {

    @Id
    @GeneratedValue
    private UUID id;

    private String deploymentName;
    private String service;
    private String image;
    private String digest;
    private String version;
    private boolean isRunning;

    @Enumerated(EnumType.STRING)
    private Status status;

    @Column(length = 65535)
    private String message;

    private Instant updatedAt;

    public enum Status {
        DISCOVERED,
        PULLING,
        APPLY_QUEUED,
        PULLED,
        PULL_FAILED,
        RUNNING,
        SUCCEEDED,
        FAILED
    }
}