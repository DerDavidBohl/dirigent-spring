package org.davidbohl.dirigent.deployments.updates;

import java.util.List;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.updates.entity.DeploymentUpdateEntity;
import org.springframework.data.repository.ListCrudRepository;

public interface DeploymentUpdateRepository extends ListCrudRepository<DeploymentUpdateEntity, UUID> {

    List<DeploymentUpdateEntity> findAllByDeploymentName(String deploymentName);

    List<DeploymentUpdateEntity> findAllByDeploymentNameAndServiceAndImage(
            String deploymentName, String service, String image);

    void deleteAllByIsRunning(boolean isRunning);

    void deleteAllByStatus(DeploymentUpdateEntity.Status status);
}