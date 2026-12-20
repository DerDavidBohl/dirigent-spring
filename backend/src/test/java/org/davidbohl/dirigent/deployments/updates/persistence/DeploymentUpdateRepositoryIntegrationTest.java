package org.davidbohl.dirigent.deployments.updates.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(classes = DeploymentUpdateRepositoryIntegrationTest.Config.class, properties = {
        "spring.datasource.url=jdbc:sqlite::memory:",
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.community.dialect.SQLiteDialect",
        "spring.main.web-application-type=none"
})
class DeploymentUpdateRepositoryIntegrationTest {
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = DeploymentUpdateEntity.class)
    @EnableJpaRepositories(basePackageClasses = DeploymentUpdateRepository.class)
    static class Config {
    }

    @Autowired
    private DeploymentUpdateRepository repository;

    @Test
    @Transactional
    void transitionsOnlyTheExpectedRunningState() {
        DeploymentUpdateEntity update = new DeploymentUpdateEntity();
        update.setDeploymentName("api");
        update.setService("web");
        update.setImage("example.test/app:latest");
        update.setRunning(true);
        update.setStatus(Status.PULLING);
        update = repository.save(update);
        assertEquals(1, repository.transitionSelection("api", "web", "example.test/app:latest",
                Status.PULLING, Status.APPLY_QUEUED, "Queued", Instant.now()));
        assertEquals(0, repository.transition(update.getId(), Status.PULLING, Status.PULLED,
                false, "Pulled", Instant.now()));
        assertEquals(1, repository.transition(update.getId(), Status.APPLY_QUEUED, Status.RUNNING,
                true, "Applying", Instant.now()));
    }
}