package org.poscompiler.core.service;

import org.poscompiler.core.dto.CliParametersDTO;

/**
 * Main console orchestration service.
 * <p>
 * Receives parsed CLI parameters and delegates processing to the
 * corresponding entity service.
 * </p>
 */
public interface ConsoleService {
    /**
     * Processes the parsed CLI parameters and returns the output file path.
     *
     * @param params parsed CLI parameters
     * @return path of the generated XML file
     * @throws IllegalArgumentException if validation fails
     * @throws RuntimeException if the entity type is unsupported
     */
    String process(CliParametersDTO params);
}
