package org.poscompiler.core.controller;

import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.util.CliUtils;
import org.springframework.boot.CommandLineRunner;

/**
 * Console controller that orchestrates the application flow.
 * <p>
 * Receives command-line arguments, parses them, and delegates
 * processing to {@link ConsoleService}. Acts as the single entry
 * point from {@code Main}, running once the Spring context is ready.
 * </p>
 */
public class ConsoleController implements CommandLineRunner {

    private final ConsoleService consoleService;

    public ConsoleController(ConsoleService consoleService) {
        this.consoleService = consoleService;
    }

    /**
     * Entry point for processing command-line arguments, invoked by Spring
     * after the application context has been initialized.
     *
     * @param args raw command-line arguments
     */
    @Override
    public void run(String... args) {
        if (CliUtils.hasEntityFlag(args)) {
            dispatch(args);
        }
    }

    /**
     * Parses and processes the command-line arguments.
     *
     * @param args raw command-line arguments
     */
    public void dispatch(String[] args) {
        CliParametersDTO params = CliUtils.parseArguments(args);
        String generatedPath = consoleService.process(params);
        System.out.println("Processing successful. Generated file: " + generatedPath);
    }
}
