package org.poscompiler;

import org.poscompiler.core.controller.ConsoleController;
import org.poscompiler.core.service.*;

public class Main {
    public static void main(String[] args) {
        ConsoleController consoleController = new ConsoleController();
        consoleController.dispatch(args);
    }
}
