package org.davidbohl.dirigent.system.api;

import org.davidbohl.dirigent.system.SystemInformation;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController()
@RequestMapping(path = "/api/v1/system-information")
public class SystemInformationController {

    private final String instanceName;
    private final String gitUrl;
    private final BuildProperties buildProperties;

    public SystemInformationController(ObjectProvider<BuildProperties> buildProperties,
            @Value("${dirigent.instanceName:Unknown Instance}") String instanceName,
            @Value("${dirigent.deployments.git.url:}") String gitUrl) {
        this.buildProperties = buildProperties.getIfAvailable();
        this.instanceName = instanceName;
        this.gitUrl = gitUrl;
    }

    @GetMapping()
    @Secured({"ROLE_ADMIN", "SCOPE_system:read"})
    public SystemInformation get() {
        String version = buildProperties == null ? "" : buildProperties.getVersion();
        return new SystemInformation(instanceName, gitUrl, version);
    }

}
