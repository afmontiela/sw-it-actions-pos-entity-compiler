package org.poscompiler.core.util;

import org.poscompiler.core.dto.CliParametersDTO;

public abstract class CliUtils {
    public static CliParametersDTO parseArguments(String[] args) {
        CliParametersDTO params = new CliParametersDTO();
        for (String arg : args) {
            if (arg.startsWith("-D") && arg.contains("=")) {
                String[] kv = arg.substring(2).split("=", 2);
                System.setProperty(kv[0], kv[1]);
            } else if (!arg.startsWith("-D")) {
                params.getPositionalArgs().add(arg);
            }
        }

        params.setEntity(System.getProperty("entity", "unknown").toLowerCase());
        params.setPost(Boolean.parseBoolean(System.getProperty("post", "false")));

        return params;
    }

}
