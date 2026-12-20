package org.davidbohl.dirigent.auth;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import jakarta.persistence.EntityManagerFactory;

import org.davidbohl.dirigent.DirigentApplication;
import org.davidbohl.dirigent.auth.account.OperatorAccountRepository;
import org.davidbohl.dirigent.auth.account.entity.OperatorAccountEntity;
import org.davidbohl.dirigent.auth.api.AuthController;
import org.davidbohl.dirigent.auth.token.MachineTokenRepository;
import org.davidbohl.dirigent.auth.token.api.MachineTokenController;
import org.davidbohl.dirigent.auth.token.entity.MachineTokenEntity;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(classes = AuthenticationComponentDiscoveryTest.Config.class, properties = {
        "spring.datasource.url=jdbc:sqlite::memory:",
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.community.dialect.SQLiteDialect"
})
class AuthenticationComponentDiscoveryTest {
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @AutoConfigurationPackage(basePackageClasses = DirigentApplication.class)
    @ComponentScan(basePackages = "org.davidbohl.dirigent.auth")
    static class Config {
    }

    @MockitoBean
    private NotificationService notificationService;

    @Autowired
    private AuthController authController;
    @Autowired
    private MachineTokenController tokenController;
    @Autowired
    private OperatorAccountRepository accountRepository;
    @Autowired
    private MachineTokenRepository tokenRepository;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void discoversAuthenticationComponentsRepositoriesAndEntities() {
        assertNotNull(authController);
        assertNotNull(tokenController);
        assertNotNull(accountRepository);
        assertNotNull(tokenRepository);
        assertNotNull(entityManagerFactory.getMetamodel().entity(OperatorAccountEntity.class));
        assertNotNull(entityManagerFactory.getMetamodel().entity(MachineTokenEntity.class));
    }
}