package org.poscompiler;

import org.junit.jupiter.api.Test;
import org.poscompiler.core.exception.XmlPostException;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.httpclient.dto.HttpResponseDTO;
import org.poscompiler.httpclient.service.HttpClientRestApi;

import java.net.ConnectException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link XmlPoster} error handling when posting to Enactor fails.
 */
class XmlPosterTest {

    @Test
    void throwsXmlPostExceptionWithCauseWhenConnectionFails() throws Exception {
        HttpClientRestApi client = mock(HttpClientRestApi.class);
        doThrow(new RuntimeException("Error al enviar POST binario a http://em:39833/rest/...",
                        new ConnectException("Connection refused")))
                .when(client).post(anyString(), any(), any(), any());

        XmlPoster poster = new XmlPoster(client, "Basic token", "/configuration/import/", "?async=false");
        Path file = Files.createTempFile("xmlposter-test-", ".xml");
        Files.writeString(file, "<Batch/>");

        XmlPostException ex = assertThrows(XmlPostException.class, () -> poster.post(file.toString()));

        assertTrue(ex.getMessage().contains("/configuration/import/"));
        assertTrue(ex.getMessage().contains("ConnectException"));
        assertNotNull(ex.getCause());
        assertTrue(ex.getCause().getCause() instanceof ConnectException);
    }

    @Test
    void throwsXmlPostExceptionWithStatusWhenEnactorRejects() throws Exception {
        HttpClientRestApi client = mock(HttpClientRestApi.class);
        doReturn(new HttpResponseDTO<String>(404, "Not Found", Map.of()))
                .when(client).post(anyString(), any(), any(), any());

        XmlPoster poster = new XmlPoster(client, "Basic token", "/configuration/import/", "?async=false");
        Path file = Files.createTempFile("xmlposter-test-", ".xml");
        Files.writeString(file, "<Batch/>");

        XmlPostException ex = assertThrows(XmlPostException.class, () -> poster.post(file.toString()));

        assertTrue(ex.getMessage().contains("HTTP 404"));
        assertTrue(ex.getMessage().contains("Not Found"));
        assertEquals(404, ex.getStatusCode());
        assertEquals("Not Found", ex.getResponseBody());
    }
}
