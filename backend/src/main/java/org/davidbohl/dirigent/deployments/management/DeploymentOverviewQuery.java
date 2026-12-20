package org.davidbohl.dirigent.deployments.management;

import java.util.List;
import java.util.Optional;

import org.davidbohl.dirigent.deployments.config.CachedDeploymentsConfigurationProvider;
import org.davidbohl.dirigent.deployments.state.DeploymentState;
import org.davidbohl.dirigent.deployments.state.DeploymentStatePersistingService;
import org.davidbohl.dirigent.deployments.state.DeploymentStatus;
import org.springframework.stereotype.Service;

@Service
public class DeploymentOverviewQuery {
    private final CachedDeploymentsConfigurationProvider configurationProvider;
    private final DeploymentStatePersistingService stateService;

    public DeploymentOverviewQuery(CachedDeploymentsConfigurationProvider configurationProvider,
            DeploymentStatePersistingService stateService) {
        this.configurationProvider = configurationProvider;
        this.stateService = stateService;
    }

    public List<DeploymentOverview> getDeployments() {
        var configuration = configurationProvider.getCachedConfiguration();
        List<DeploymentState> states = stateService.getDeploymentStates();
        return configuration.deployments().stream().map(deployment -> {
            Optional<DeploymentState> state = states.stream()
                    .filter(candidate -> candidate.getName().equals(deployment.name()))
                    .findFirst();
            return new DeploymentOverview(deployment.name(), deployment.source(), deployment.order(),
                    state.isPresent() ? state.get().getState() : DeploymentStatus.UNKNOWN,
                    state.isPresent() ? state.get().getMessage() : "");
        }).toList();
    }
}