package org.poscompiler.core.context;

import org.poscompiler.core.Constants;
import org.poscompiler.core.controller.ConsoleController;
import org.poscompiler.core.factory.ConverterFactory;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.service.impl.ConsoleServiceImpl;
import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.poscompiler.httpclient.service.impl.JavaNativeHttpClient;
import org.poscompiler.store.service.StoreService;
import org.poscompiler.store.service.impl.StoreServiceImpl;
import org.poscompiler.user.service.UserService;
import org.poscompiler.user.service.impl.UserServiceImpl;

import java.util.HashMap;
import java.util.Map;

public final class ApplicationContext {

    private static ApplicationContext instance;

    private final Map<Class<?>, Object> beanRegistry = new HashMap<>();

    private ApplicationContext() {
        bootstrapContainer();
    }

    public static synchronized ApplicationContext getInstance() {
        if (instance == null) {
            instance = new ApplicationContext();
        }
        return instance;
    }

    private void bootstrapContainer() {
        System.out.println("[IoC] Inicializando contenedor de Beans...");

        HttpClientRestApi clientRestApi = new JavaNativeHttpClient(Constants.API_ENACTOR_URL);
        beanRegistry.put(HttpClientRestApi.class, clientRestApi);

        UserService userService = new UserServiceImpl(
                ConverterFactory.createUserConverter(),
                clientRestApi
        );
        beanRegistry.put(UserService.class, userService);

        StoreService storeService = new StoreServiceImpl(
                ConverterFactory.createStoreConverter(),
                clientRestApi
        );
        beanRegistry.put(StoreService.class, storeService);

        ConsoleService consoleService = new ConsoleServiceImpl(userService, storeService);
        beanRegistry.put(ConsoleService.class, consoleService);

        ConsoleController consoleController = new ConsoleController(consoleService);
        beanRegistry.put(ConsoleController.class, consoleController);

        System.out.println("[IoC] Todos los Beans se han registrado exitosamente!");
    }

    @SuppressWarnings("unchecked")
    public <T> T getBean(Class<T> beanClass) {
        T bean = (T) beanRegistry.get(beanClass);
        if (bean == null) {
            throw new RuntimeException("No se encontró ningún Bean registrado para la clase: " + beanClass.getName());
        }
        return bean;
    }
}