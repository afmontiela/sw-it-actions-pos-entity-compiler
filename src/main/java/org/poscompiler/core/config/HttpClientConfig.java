package org.poscompiler.core.config;

import org.poscompiler.core.Constants;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.httpclient.service.HttpClientRestApi;
import org.poscompiler.httpclient.service.impl.JavaNativeHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration for the Enactor REST client and the XML poster.
 * <p>
 * Replaces the wiring previously done in the manual IoC container
 * {@code ApplicationContext#bootstrapContainer()}.
 * </p>
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public HttpClientRestApi httpClientRestApi(
            @Value("${API_ENACTOR_URL:http://localhost:39833/WebRestApi/rest}") String url) {
        return new JavaNativeHttpClient(url);
    }

    /**
     * @param apiAuth    value of {@code API_AUTH} from the {@code .env} file
     *                   (exposed as a Spring property source by spring-dotenv),
     *                   empty string if not provided so startup never fails
     * @param httpClient the REST client used to POST the XML
     * @return the configured {@link XmlPoster}
     */
    @Bean
    public XmlPoster xmlPoster(HttpClientRestApi httpClient,
                               @Value("${API_AUTH:}") String apiAuth) {
        return new XmlPoster(
                httpClient,
                apiAuth,
                Constants.API_ENACTOR_URL_IMPORT,
                Constants.API_ENACTOR_URL_ASYNC_FALSE
        );
    }
}
