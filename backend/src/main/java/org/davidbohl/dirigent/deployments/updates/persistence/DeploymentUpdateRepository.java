package org.davidbohl.dirigent.deployments.updates.persistence;

import java.util.List;
import java.util.UUID;
import java.time.Instant;

import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeploymentUpdateRepository extends ListCrudRepository<DeploymentUpdateEntity, UUID> {

    List<DeploymentUpdateEntity> findAllByDeploymentName(String deploymentName);

    List<DeploymentUpdateEntity> findAllByDeploymentNameAndServiceAndImage(
            String deploymentName, String service, String image);

    void deleteAllByIsRunning(boolean isRunning);

    void deleteAllByStatus(DeploymentUpdateEntity.Status status);

    @Modifying
    @Query("update deployment_update u set u.status = :next, u.message = :message, u.updatedAt = :updatedAt where u.deploymentName = :deploymentName and u.service = :service and u.image = :image and u.status = :expected and u.isRunning = true")
    int transitionSelection(@Param("deploymentName") String deploymentName, @Param("service") String service,
            @Param("image") String image, @Param("expected") DeploymentUpdateEntity.Status expected,
            @Param("next") DeploymentUpdateEntity.Status next, @Param("message") String message,
            @Param("updatedAt") Instant updatedAt);

    @Modifying
    @Query("update deployment_update u set u.status = :next, u.isRunning = :running, u.message = :message, u.updatedAt = :updatedAt where u.id = :id and u.status = :expected and u.isRunning = true")
    int transition(@Param("id") UUID id, @Param("expected") DeploymentUpdateEntity.Status expected,
            @Param("next") DeploymentUpdateEntity.Status next, @Param("running") boolean running,
            @Param("message") String message, @Param("updatedAt") Instant updatedAt);
}