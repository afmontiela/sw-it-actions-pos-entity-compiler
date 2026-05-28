package org.poscompiler;

import org.poscompiler.core.context.ApplicationContext;
import org.poscompiler.core.controller.ConsoleController;

public class Main {
    public static void main(String[] args) {
        ConsoleController consoleController = ApplicationContext.getInstance().getBean(ConsoleController.class);
        consoleController.dispatch(args);
    }
}
