package org.poscompiler.store.service.impl;

import org.poscompiler.store.binding.StoreBatch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

public class StoreNamespaceDecorator {

    private static final Map<String, String> NAMESPACES = loadNamespaces();
    private static final Pattern STORE_TAG_PATTERN = Pattern.compile("<retail:store[^>]*>");

    private static Map<String, String> loadNamespaces() {
        Map<String, String> map = new LinkedHashMap<>();
        try (var is = StoreNamespaceDecorator.class
                .getClassLoader().getResourceAsStream("config/store-namespaces.properties")) {
            Properties props = new Properties();
            props.load(is);
            props.forEach((k, v) -> map.put((String) k, (String) v));
        } catch (Exception e) {
            throw new RuntimeException("Failed to load store-namespaces.properties", e);
        }
        return Map.copyOf(map);
    }

    public void decorate(Path xmlPath) {
        try {
            String xml = Files.readString(xmlPath, StandardCharsets.UTF_8);
            xml = stripBatchNamespace(xml);
            xml = injectStoreNamespaces(xml);
            Files.writeString(xmlPath, xml, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Error decorating store XML", e);
        }
    }

    private String stripBatchNamespace(String xml) {
        String result = xml.replaceAll("<(\\w+:)?Batch[^>]*>", "<Batch>");
        result = result.replaceAll("</(\\w+:)?Batch>", "</Batch>");
        return result;
    }

    private String injectStoreNamespaces(String xml) {
        StringBuilder nsBuilder = new StringBuilder();
        NAMESPACES.forEach((prefix, uri) ->
                nsBuilder.append(" xmlns:").append(prefix).append("=\"").append(uri).append("\""));
        String nsBlock = nsBuilder.toString();

        return STORE_TAG_PATTERN.matcher(xml).replaceAll(match -> {
            if (match.group().contains("xmlns:")) {
                return match.group();
            }
            return "<retail:store" + nsBlock + ">";
        });
    }

    public boolean supports(Class<?> batchType) {
        return StoreBatch.class.equals(batchType);
    }
}
