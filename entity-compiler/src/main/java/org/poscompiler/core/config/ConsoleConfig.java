package org.poscompiler.core.config;

import org.poscompiler.core.controller.ConsoleController;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.service.EntityService;
import org.poscompiler.core.service.impl.ConsoleServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * Spring wiring for the console layer.
 * <p>
 * The {@code Map<String, EntityService>} is injected by Spring keyed by bean name
 * (user, store, exchangerate, commercialhierarchy), which matches the entity flag
 * values expected by {@link ConsoleServiceImpl}.
 * </p>
 */
@Configuration
public class ConsoleConfig {

    @Bean
    public ConsoleService consoleService(Map<String, EntityService> entityServices) {
        return new ConsoleServiceImpl(entityServices);
    }

    @Bean
    public ConsoleController consoleController(ConsoleService consoleService) {
        return new ConsoleController(consoleService);
    }
}
