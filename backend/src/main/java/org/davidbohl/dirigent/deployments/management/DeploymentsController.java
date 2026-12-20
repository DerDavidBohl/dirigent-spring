package org.davidbohl.dirigent.deployments.management;

import java.util.List;

import org.davidbohl.dirigent.deployments.management.event.AllDeploymentsStartRequestedEvent;
import org.davidbohl.dirigent.deployments.management.event.NamedDeploymentStartRequestedEvent;
import org.davidbohl.dirigent.deployments.management.event.NamedDeploymentStopRequestedEvent;
import org.davidbohl.dirigent.deployments.management.exception.DeploymentNameNotFoundException;
import org.davidbohl.dirigent.deployments.management.model.DeploymentDto;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController()
@RequestMapping(path = "/api/v1/deployments")
public class DeploymentsController {

    private final ApplicationEventPublisher applicationEventPublisher;
    private final DeploymentOverviewQuery deploymentOverviewQuery;

    public DeploymentsController(ApplicationEventPublisher applicationEventPublisher,
                                 DeploymentOverviewQuery deploymentOverviewQuery) {
        this.applicationEventPublisher = applicationEventPublisher;
        this.deploymentOverviewQuery = deploymentOverviewQuery;
    }

    @PostMapping("/{name}/start")
    @Secured({"ROLE_ADMIN", "SCOPE_deployments:write"})
    public void startDeployment(@PathVariable String name, @RequestParam(required = false) boolean forceRecreate) {
        applicationEventPublisher.publishEvent(new NamedDeploymentStartRequestedEvent(this, name, forceRecreate));
    }

    @PostMapping("/{name}/stop")
    @Secured({"ROLE_ADMIN", "SCOPE_deployments:write"})
    public void stopDeployment(@PathVariable String name) {
        applicationEventPublisher.publishEvent(new NamedDeploymentStopRequestedEvent(this, name));
    }

    @PostMapping("/all/start")
    @Secured({"ROLE_ADMIN", "SCOPE_deployments:write"})
    public void startAllDeployments(@RequestParam(required = false) boolean forceRecreate) {
        applicationEventPublisher.publishEvent(new AllDeploymentsStartRequestedEvent(this, forceRecreate));
    }

    @GetMapping()
    @Secured({"ROLE_ADMIN", "SCOPE_deployments:read"})
    public List<DeploymentDto> getDeployments() {
        return deploymentOverviewQuery.getDeployments().stream()
            .map(deployment -> new DeploymentDto(deployment.name(), deployment.source(), deployment.order(),
                deployment.state(), deployment.message()))
                .toList();
    }

    @ExceptionHandler(DeploymentNameNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleDeploymentNotFound(DeploymentNameNotFoundException exception) {

        ProblemDetail body = ProblemDetail.forStatus(404);
        body.setDetail(exception.getMessage());
        return ResponseEntity.of(body).build();
    }
}
