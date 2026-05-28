package org.poscompiler.core.util;

import org.poscompiler.core.Constants;
import org.poscompiler.core.dto.CliParametersDTO;

public abstract class CliUtils {
    public static CliParametersDTO parseArguments(String[] args) {
        CliParametersDTO params = new CliParametersDTO();
        for (String arg : args) {
            if (arg.startsWith(Constants.CLI_FLAG_STARTED) && arg.contains(Constants.CLI_FLAG_EQUAL)) {
                String[] kv = arg.substring(Constants.CLI_FLAG_START_INDEX).split(Constants.CLI_FLAG_EQUAL, Constants.CLI_FLAG_LEN);
                System.setProperty(kv[0], kv[1]);
            } else if (!arg.startsWith(Constants.CLI_FLAG_STARTED)) {
                params.getPositionalArgs().add(arg);
            }
        }

        params.setEntity(System.getProperty(Constants.CLI_FLAG_FIELD, Constants.CLI_FLAG_ENTITY_UNKNOWN).toLowerCase());
        params.setPost(Boolean.parseBoolean(
                System.getProperty(Constants.CLI_FLAG_SHOULD_POST, Constants.CLI_FLAG_SHOULD_POST_DEFAULT_VALUE))
        );

        return params;
    }

}
