package org.poscompiler.core.exception;

/**
 * Thrown when posting a generated XML file to the Enactor REST API fails,
 * either because the connection could not be established or because Enactor
 * responded with a non-2xx HTTP status.
 */
public class XmlPostException extends RuntimeException {

    private final String url;
    private final Integer statusCode;
    private final String responseBody;

    public XmlPostException(String message, String url, Throwable cause) {
        super(message, cause);
        this.url = url;
        this.statusCode = null;
        this.responseBody = null;
    }

    public XmlPostException(String message, String url, int statusCode, String responseBody) {
        super(message);
        this.url = url;
        this.statusCode = statusCode;
        this.responseBody = responseBody;
    }

    public String getUrl() {
        return url;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public String getResponseBody() {
        return responseBody;
    }
}
