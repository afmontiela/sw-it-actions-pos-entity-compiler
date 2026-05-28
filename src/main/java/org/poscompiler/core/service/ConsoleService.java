package org.poscompiler.core.service;

import org.poscompiler.core.dto.CliParametersDTO;

public interface ConsoleService {
    String process(CliParametersDTO params);
}
