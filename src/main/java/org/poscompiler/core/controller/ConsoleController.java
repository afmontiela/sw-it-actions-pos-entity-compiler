package org.poscompiler.core.controller;

import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.util.CliUtils;

public class ConsoleController {

    private final ConsoleService consoleService;

    public ConsoleController(ConsoleService consoleService) {
        this.consoleService = consoleService;
    }

    public void dispatch(String[] args) {
        CliParametersDTO params = CliUtils.parseArguments(args);
        String generatedPath = consoleService.process(params);
        System.out.println("Procesamiento exitoso. Archivo generado en: " + generatedPath);
    }
}