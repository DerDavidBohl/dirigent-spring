package org.davidbohl.dirigent.deployments.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.davidbohl.dirigent.deployments.state.entity.DeploymentStateEntity;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import com.fasterxml.jackson.databind.ObjectMapper;

class DeploymentStatePersistingServiceTest {

    @Test
    void mapsPersistedStateToTheExistingJsonShape() throws Exception {
        DeploymentStateRepository repository = mock(DeploymentStateRepository.class);
        when(repository.findAll()).thenReturn(List.of(
                new DeploymentStateEntity("web", DeploymentStatus.RUNNING, "healthy")));
        DeploymentStatePersistingService service = new DeploymentStatePersistingService(repository,
                mock(ApplicationEventPublisher.class));

        DeploymentState state = service.getDeploymentStates().getFirst();

        assertEquals("web", state.getName());
        assertEquals(DeploymentStatus.RUNNING, state.getState());
        assertEquals("healthy", state.getMessage());
        ObjectMapper mapper = new ObjectMapper();
        assertEquals(mapper.readTree("{\"name\":\"web\",\"state\":\"RUNNING\",\"message\":\"healthy\"}"),
                mapper.valueToTree(state));
    }
}