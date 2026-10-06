package org.poscompiler.core.service.impl;

import org.poscompiler.core.dto.CliParametersDTO;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.service.EntityService;

import java.util.List;
import java.util.Map;

/**
 * Implementation of {@link ConsoleService}.
 * <p>
 * Validates CLI parameters and delegates processing to the matching
 * {@link EntityService} based on the entity flag.
 * Open for extension: new entities are added by registering them in the map.
 * </p>
 */
public class ConsoleServiceImpl implements ConsoleService {

    private final Map<String, EntityService> services;

    public ConsoleServiceImpl(Map<String, EntityService> services) {
        this.services = services;
    }

    @Override
    public String process(CliParametersDTO params) {
        validate(params);
        String entity = params.getEntity();
        List<String> pathList = params.getPositionalArgs();

        EntityService service = services.get(entity);
        if (service == null) {
            throw new RuntimeException("Unsupported entity: " + entity +
                    ". Supported entities: " + services.keySet());
        }

        return service.process(
                pathList.get(0), pathList.get(1), pathList.get(2),
                params.isPost()
        );
    }

    private void validate(CliParametersDTO params) {
        if ("unknown".equals(params.getEntity())) {
            throw new IllegalArgumentException("Specify an entity using -Dentity=" +
                    String.join("|", services.keySet()));
        }
        if (params.getPositionalArgs().size() < 3) {
            throw new IllegalArgumentException("Missing required positional arguments (input, xsd, output).");
        }
    }
}
