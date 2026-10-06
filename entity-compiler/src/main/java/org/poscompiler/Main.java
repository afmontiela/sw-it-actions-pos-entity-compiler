package org.poscompiler;

import org.poscompiler.core.controller.ConsoleController;
import org.poscompiler.core.util.CliUtils;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the POS Entity Compiler application.
 * <p>Runs in CLI mode when {@code -Dentity} is present (delegating to
 * {@link ConsoleController} via a {@code CommandLineRunner}) and starts the
 * embedded web server (REST API) otherwise.</p>
 */
@SpringBootApplication
public class Main {

    public static void main(String[] args) {
        if (CliUtils.hasEntityFlag(args)) {
            SpringApplication app = new SpringApplication(Main.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            System.exit(SpringApplication.exit(app.run(args)));
        } else {
            SpringApplication.run(Main.class, args);
        }
    }
}
