package org.poscompiler.core.service.impl;

import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.store.service.StoreService;
import org.poscompiler.user.service.UserService;

import java.util.List;

/**
 * Implementation of {@link ConsoleService}.
 * <p>
 * Validates CLI parameters and delegates processing to the user or
 * store service based on the entity flag.
 * </p>
 */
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
            default -> throw new RuntimeException("Unsupported entity: " + entity);
        };
    }

    /**
     * Validates the CLI parameters before processing.
     *
     * @param params the parsed CLI parameters
     * @throws IllegalArgumentException if entity is unknown or positional args are insufficient
     */
    private void validate(CliParametersDTO params) {
        if ("unknown".equals(params.getEntity())) {
            throw new IllegalArgumentException("Specify an entity using -Dentity=user|store");
        }
        if (params.getPositionalArgs().size() < 3) {
            throw new IllegalArgumentException("Missing required positional arguments (input, xsd, output).");
        }
    }
}
