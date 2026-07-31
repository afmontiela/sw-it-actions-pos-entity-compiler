package org.poscompiler.core.context;

import io.github.cdimascio.dotenv.Dotenv;
import org.poscompiler.core.Constants;
import org.poscompiler.core.controller.ConsoleController;
import org.poscompiler.core.factory.ConverterFactory;
import org.poscompiler.core.service.ConsoleService;
import org.poscompiler.core.service.EntityService;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.core.service.impl.ConsoleServiceImpl;
import org.poscompiler.core.service.impl.EntityServiceImpl;
import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.poscompiler.httpclient.service.impl.JavaNativeHttpClient;

import java.util.HashMap;
import java.util.Map;

/**
 * Manual IoC container (Singleton) that manages the application beans.
 * <p>
 * Replaces Spring dependency injection with an internal bean registry.
 * Dependencies are explicitly wired in {@link #bootstrapContainer()}
 * and stored by type for retrieval via {@link #getBean(Class)}.
 * </p>
 */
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
        System.out.println("[IoC] Initializing bean container...");

        /*
            Client Rest API
         */
        HttpClientRestApi clientRestApi = new JavaNativeHttpClient(Constants.API_ENACTOR_URL);
        beanRegistry.put(HttpClientRestApi.class, clientRestApi);

        /*
            Load ENV vars
         */
        String authToken = Dotenv.load().get("API_AUTH");

        /*
            Xml poster for send xml to Enactor
         */
        XmlPoster xmlPoster = new XmlPoster(
                clientRestApi,
                authToken,
                Constants.API_ENACTOR_URL_IMPORT,
                Constants.API_ENACTOR_URL_ASYNC_FALSE
        );
        beanRegistry.put(XmlPoster.class, xmlPoster);

        /*
            ======================================================
            Beans to convert internal entities to Enactor Entities
            ======================================================
         */
        Map<String, EntityService> entityServices = new HashMap<>();

        /*
            User converter
         */
        EntityService userService = new EntityServiceImpl(
                ConverterFactory.createUserConverter(),
                xmlPoster,
                "users"
        );
        entityServices.put("user", userService);

        /*
            Store converter
         */
        EntityService storeService = new EntityServiceImpl(
                ConverterFactory.createStoreConverter(),
                xmlPoster,
                "stores"
        );
        entityServices.put("store", storeService);

        /*
            Exchangerate converter
         */
        EntityService exchangerateService = new EntityServiceImpl(
                ConverterFactory.createExchangeRateConverter(),
                xmlPoster,
                "exchangerates"
        );
        entityServices.put("exchangerate", exchangerateService);

        /*
            Commercial hierarchy converter
         */
        EntityService commercialHierarchyService = new EntityServiceImpl(
                ConverterFactory.createCommercialHierarchyConverter(),
                xmlPoster,
                "mmgroups"
        );
        entityServices.put("commercialhierarchy", commercialHierarchyService);

        /*
            Console service
         */
        ConsoleService consoleService = new ConsoleServiceImpl(entityServices);
        beanRegistry.put(ConsoleService.class, consoleService);

        /*
            Console controller
         */
        ConsoleController consoleController = new ConsoleController(consoleService);
        beanRegistry.put(ConsoleController.class, consoleController);

        System.out.println("[IoC] All beans registered successfully!");
    }

    /**
     * Retrieves a registered bean by its type.
     *
     * @param beanClass the requested bean class
     * @param <T>       the bean type
     * @return the single registered instance of the bean
     * @throws RuntimeException if no bean is registered for the given class
     */
    @SuppressWarnings("unchecked")
    public <T> T getBean(Class<T> beanClass) {
        T bean = (T) beanRegistry.get(beanClass);
        if (bean == null) {
            throw new RuntimeException("No bean registered for class: " + beanClass.getName());
        }
        return bean;
    }
}