package org.poscompiler.core.service.impl;

import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.store.service.StoreService;
import org.poscompiler.user.service.UserService;

import java.util.List;

public class ConsoleServiceImpl implements ConsoleService {

    private final UserService userService;
    private final StoreService storeService;

    public ConsoleServiceImpl(UserService userService, StoreService storeService) {
        this.userService = userService;
        this.storeService = storeService;
    }

    @Override
    public String process(CliParametersDTO params) {
        validate(params);
        String entity = params.getEntity();
        List<String> pathList = params.getPositionalArgs();

        return switch (entity) {
            case "user" -> userService.buildUsersFromCSVtoXML(
                    pathList.get(0), pathList.get(1), pathList.get(2),
                    params.isPost()
            );
            case "store" -> storeService.buildStoresFromTxtToXML(
                    pathList.get(0), pathList.get(1), pathList.get(2),
                    params.isPost()
            );
            default -> throw new RuntimeException(entity + " no soportado");
        };
    }

    private void validate(CliParametersDTO params) {
        if ("unknown".equals(params.getEntity())) {
            throw new IllegalArgumentException("Debe especificar una entidad usando -Dentity=user|store");
        }
        if (params.getPositionalArgs().size() < 3) {
            throw new IllegalArgumentException("Faltan argumentos posicionales requeridos (origen, xsd, destino).");
        }
    }
}
