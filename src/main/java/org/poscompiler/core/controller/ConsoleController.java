package org.poscompiler.core.controller;

import org.poscompiler.core.Constants;
import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.factory.ConverterFactory;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.service.impl.ConsoleServiceImpl;
import org.poscompiler.core.util.CliUtils;
import org.poscompiler.httpclient.service.impl.JavaNativeHttpClient;
import org.poscompiler.store.service.StoreService;
import org.poscompiler.store.service.impl.StoreServiceImpl;
import org.poscompiler.user.service.UserService;
import org.poscompiler.user.service.impl.UserServiceImpl;

public class ConsoleController {

    private final ConsoleService consoleService;

    // TODO: inyectar depencias al estilo de @Autowired
    public ConsoleController() {
        UserService userService = new UserServiceImpl(
                ConverterFactory.createUserConverter(),
                new JavaNativeHttpClient(Constants.API_ENACTOR_URL)
        );
        StoreService storeService = new StoreServiceImpl(
                ConverterFactory.createStoreConverter(),
                new JavaNativeHttpClient(Constants.API_ENACTOR_URL)
        );
        this.consoleService = new ConsoleServiceImpl(userService, storeService);
    }

    public void dispatch(String[] args) {
        CliParametersDTO params = CliUtils.parseArguments(args);
        String generatedPath = consoleService.process(params);
        System.out.println("Procesamiento exitoso. Archivo generado en: " + generatedPath);
    }
}