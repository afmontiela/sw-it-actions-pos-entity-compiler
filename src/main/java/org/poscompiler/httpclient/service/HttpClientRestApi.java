package org.poscompiler.httpclient.service;

import org.poscompiler.httpclient.dto.HttpResponseDTO;

import java.util.Map;

public interface HttpClientRestApi {

    HttpResponseDTO<String> postFile(String path, String fileName, byte[] fileContent, Map<String, String> headers);

    <T> HttpResponseDTO<T> post(String path, Object body, Class<T> responseType, Map<String, String> headers);

    <T> HttpResponseDTO<T> get(String path, Class<T> responseType, Map<String, String> headers);
}