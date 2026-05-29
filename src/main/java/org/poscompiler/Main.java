package org.poscompiler;

import org.poscompiler.core.context.ApplicationContext;
import org.poscompiler.core.controller.ConsoleController;

/**
 * Entry point for the POS Entity Compiler application.
 * <p>Bootstraps the {@link ApplicationContext} and delegates command-line arguments
 * to {@link ConsoleController#dispatch(String[])}.</p>
 */
public class Main {
    /**
     * Application entry point. Bootstraps the IoC container and dispatches CLI arguments.
     *
     * @param args command-line arguments passed to {@link ConsoleController#dispatch(String[])}
     */
    public static void main(String[] args) {
        ConsoleController consoleController = ApplicationContext.getInstance().getBean(ConsoleController.class);
        consoleController.dispatch(args);
    }
}
