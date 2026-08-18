package org.poscompiler;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the POS Entity Compiler application.
 * <p>Boots the Spring container (replacing the former manual IoC {@code ApplicationContext})
 * and delegates command-line arguments to {@link org.poscompiler.core.controller.ConsoleController},
 * which runs as a {@link org.springframework.boot.CommandLineRunner}.</p>
 */
@SpringBootApplication
public class Main {

    /**
     * Application entry point. Starts the Spring context and dispatches CLI arguments
     * via the registered {@code CommandLineRunner}.
     *
     * @param args command-line arguments, including {@code -Dkey=value} flags and
     *             the positional {@code <input> <xsd> <outputDir>} arguments
     */
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(Main.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        System.exit(SpringApplication.exit(app.run(args)));
    }
}
