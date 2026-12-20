package org.davidbohl.dirigent.deployments.updates.api;

import java.util.List;

import org.davidbohl.dirigent.deployments.updates.application.DeploymentUpdateService;
import org.davidbohl.dirigent.deployments.updates.api.dto.DeploymentUpdateDto;
import org.davidbohl.dirigent.deployments.updates.api.dto.DeploymentUpdateCheckStatus;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/deployment-updates")
public class DeploymentUpdateController {

    private final DeploymentUpdateService service;

    public DeploymentUpdateController(DeploymentUpdateService service) {
        this.service = service;
    }

    @GetMapping
    @Secured({"ROLE_ADMIN", "SCOPE_updates:read"})
    public List<DeploymentUpdateDto> getDeploymentUpdates() {
        return service.getDeploymentUpdates();
    }

    @GetMapping("/check/status")
    @Secured({"ROLE_ADMIN", "SCOPE_updates:read"})
    public DeploymentUpdateCheckStatus getCheckStatus() {
        return service.getCheckStatus();
    }

    @PostMapping("/check")
    @Secured({"ROLE_ADMIN", "SCOPE_updates:write"})
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DeploymentUpdateCheckStatus checkForUpdates() {
        return new DeploymentUpdateCheckStatus(service.requestScan());
    }

    @PostMapping("/run")
    @Secured({"ROLE_ADMIN", "SCOPE_updates:write"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void applyUpdate(@RequestBody DeploymentUpdateDto request) {
        try {
            service.runDeploymentUpdate(request);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }
    }
}