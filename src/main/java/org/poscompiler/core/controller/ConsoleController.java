package org.poscompiler.core.controller;

import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.util.CliUtils;

/**
 * Console controller that orchestrates the application flow.
 * <p>
 * Receives command-line arguments, parses them, and delegates
 * processing to {@link ConsoleService}. Acts as the single entry
 * point from {@code Main}.
 * </p>
 */
public class ConsoleController {

    private final ConsoleService consoleService;

    public ConsoleController(ConsoleService consoleService) {
        this.consoleService = consoleService;
    }

    /**
     * Entry point for processing command-line arguments.
     *
     * @param args raw command-line arguments
     */
    public void dispatch(String[] args) {
        CliParametersDTO params = CliUtils.parseArguments(args);
        String generatedPath = consoleService.process(params);
        System.out.println("Processing successful. Generated file: " + generatedPath);
    }
}