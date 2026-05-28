package org.poscompiler.core.controller;

import org.poscompiler.core.Constants;
import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.factory.ConverterFactory;
import org.poscompiler.core.util.CliUtils;
import org.poscompiler.httpclient.service.impl.JavaNativeHttpClient;
import org.poscompiler.store.service.StoreService;
import org.poscompiler.store.service.impl.StoreServiceImpl;
import org.poscompiler.user.service.UserService;
import org.poscompiler.user.service.impl.UserServiceImpl;

import java.util.List;

public class ConsoleController {

    private final UserService userService;
    private final StoreService storeService;

    public ConsoleController() {
        this.userService = new UserServiceImpl(
                ConverterFactory.createUserConverter(),
                new JavaNativeHttpClient(Constants.API_ENACTOR_URL)
        );
        this.storeService = new StoreServiceImpl(
                ConverterFactory.createStoreConverter(),
                new JavaNativeHttpClient(Constants.API_ENACTOR_URL)
        );
    }

    public void dispatch(String[] args) {
        CliParametersDTO cliParametersDTO = CliUtils.parseArguments(args);
        validate(cliParametersDTO);
        String entity = cliParametersDTO.getEntity();
        List<String> pathList = cliParametersDTO.getPositionalArgs();
        String generatedPath = "";
        switch (entity) {
            case "user":
                generatedPath = userService.buildUsersFromCSVtoXML(
                        pathList.get(0), pathList.get(1), pathList.get(2),
                        cliParametersDTO.isPost()
                );
                break;
            case "store":
                generatedPath = storeService.buildStoresFromTxtToXML(
                        pathList.get(0), pathList.get(1), pathList.get(2),
                        cliParametersDTO.isPost()
                );
                break;
            default:
                throw new RuntimeException(entity +" no soportado");
        }

        System.out.println("Procesamiento exitoso. Archivo generado en: " + generatedPath);
    }

    private void validate(CliParametersDTO params) {
        if ("unknown".equals(params.getEntity())) {
            throw new IllegalArgumentException("Debe especificar una entidad usando -Dentity=user|store");
        }
        if (params.getPositionalArgs().size() < 3) {
            throw new IllegalArgumentException("Faltan argumentos posicionales requeridos (origen, xsd, destino).");
        }
    }
/*
    private String executeBusinessLogic(CliParameters params) {
        String inputPath = params.getPositionalArgs().get(0);
        String xsdPath = params.getPositionalArgs().get(1);
        String outputDir = params.getPositionalArgs().get(2);

        String generatedPath;

        switch (params.getEntity()) {
            case "user", "users" -> {
                String output = buildOutputPath(outputDir, "user");
                if (new File(inputPath).isDirectory()) {
                    userService.processFolder(inputPath, xsdPath, output);
                } else {
                    userService.process(inputPath, xsdPath, output);
                }
                generatedPath = output;
            }
            case "store", "stores" -> {
                String output = buildOutputPath(outputDir, "store");
                storeService.process(inputPath, xsdPath, output);
                generatedPath = output;
            }
            default -> throw new IllegalArgumentException("Entidad no soportada: " + params.getEntity());
        }

        System.out.println("Procesamiento exitoso. Archivo generado en: " + generatedPath);
        return generatedPath;
    }

    private void printUsage() {
        System.out.println("\nUso correcto del sistema:");
        System.out.println("java -jar pos-compiler.jar -Dentity=user|store [-Dpost=true|false] <inputPath> <xsdPath> <outputDir>");
    }

 */
}