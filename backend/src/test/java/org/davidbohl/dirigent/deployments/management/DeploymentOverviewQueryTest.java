package org.davidbohl.dirigent.deployments.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.davidbohl.dirigent.deployments.config.CachedDeploymentsConfigurationProvider;
import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.config.model.DeploynentConfiguration;
import org.davidbohl.dirigent.deployments.state.DeploymentState;
import org.davidbohl.dirigent.deployments.state.DeploymentStatePersistingService;
import org.davidbohl.dirigent.deployments.state.DeploymentStatus;
import org.junit.jupiter.api.Test;

class DeploymentOverviewQueryTest {

    @Test
    void joinsConfiguredDeploymentsWithStateAndDefaultsMissingState() {
        CachedDeploymentsConfigurationProvider configuration = mock(CachedDeploymentsConfigurationProvider.class);
        when(configuration.getCachedConfiguration()).thenReturn(new DeploynentConfiguration(List.of(
                new Deployment("web", "web-repo", 1, null),
                new Deployment("api", "api-repo", 2, null)), false));
        DeploymentStatePersistingService states = mock(DeploymentStatePersistingService.class);
        when(states.getDeploymentStates()).thenReturn(List.of(
                new DeploymentState("web", DeploymentStatus.RUNNING, "healthy"),
                new DeploymentState("removed", DeploymentStatus.STOPPED, "old")));

        List<DeploymentOverview> result = new DeploymentOverviewQuery(configuration, states).getDeployments();

        assertEquals(List.of(
                new DeploymentOverview("web", "web-repo", 1, DeploymentStatus.RUNNING, "healthy"),
                new DeploymentOverview("api", "api-repo", 2, DeploymentStatus.UNKNOWN, "")), result);
    }
}