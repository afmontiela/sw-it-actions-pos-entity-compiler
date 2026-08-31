package org.poscompiler;

import org.junit.jupiter.api.Test;
import org.poscompiler.core.controller.ConsoleController;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.service.EntityService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Smoke test that boots the Spring context and verifies the four entity
 * services are registered under the exact keys used by the CLI.
 * <p>The {@link ConsoleController} runner is mocked so it does not execute
 * during context startup.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ContextLoadsTest {

    @MockitoBean
    private ConsoleController consoleController;

    @Autowired
    private Map<String, EntityService> entityServices;

    @Autowired
    private ConsoleService consoleService;

    @Autowired
    private Environment environment;

    @Test
    void contextLoadsAndRegistersAllEntities() {
        assertNotNull(consoleService);
        assertEquals(7, entityServices.size());
        assertTrue(entityServices.containsKey("user"));
        assertTrue(entityServices.containsKey("store"));
        assertTrue(entityServices.containsKey("exchangerate"));
        assertTrue(entityServices.containsKey("commercialhierarchy"));
        assertTrue(entityServices.containsKey("letters"));
        assertTrue(entityServices.containsKey("employee"));
        assertTrue(entityServices.containsKey("subbrand"));
    }

    @Test
    void dotenvExposesApiAuth() {
        assumeTrue(Files.exists(Paths.get(".env")),
                "Skipped: no .env file in the working directory");
        String apiAuth = environment.getProperty("API_AUTH");
        assertNotNull(apiAuth);
        assertTrue(apiAuth.startsWith("Basic "),
                "API_AUTH should be exposed as a Spring property source by spring-dotenv");
    }
}
