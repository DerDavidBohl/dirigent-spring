package org.davidbohl.dirigent.deployments.management;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.davidbohl.dirigent.deployments.state.DeploymentState;
import org.davidbohl.dirigent.deployments.state.DeploymentStatePersistingService;
import org.davidbohl.dirigent.deployments.state.DeploymentStatesController;
import org.davidbohl.dirigent.deployments.state.DeploymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DeploymentReadApiTest {

    @Test
    void deploymentAndStateEndpointsKeepTheirResponseFields() throws Exception {
        DeploymentOverviewQuery overview = mock(DeploymentOverviewQuery.class);
        when(overview.getDeployments()).thenReturn(List.of(
                new DeploymentOverview("web", "repo", 1, DeploymentStatus.RUNNING, "healthy")));
        DeploymentStatePersistingService states = mock(DeploymentStatePersistingService.class);
        when(states.getDeploymentStates()).thenReturn(List.of(
                new DeploymentState("web", DeploymentStatus.RUNNING, "healthy")));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new DeploymentsController(mock(ApplicationEventPublisher.class), overview),
                new DeploymentStatesController(states)).build();

        mvc.perform(get("/api/v1/deployments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("web"))
                .andExpect(jsonPath("$[0].source").value("repo"))
                .andExpect(jsonPath("$[0].order").value(1))
                .andExpect(jsonPath("$[0].state").value("RUNNING"))
                .andExpect(jsonPath("$[0].message").value("healthy"));
        mvc.perform(get("/api/v1/deployment-states"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("web"))
                .andExpect(jsonPath("$[0].state").value("RUNNING"))
                .andExpect(jsonPath("$[0].message").value("healthy"));
    }
}