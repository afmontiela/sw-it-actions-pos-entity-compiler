package org.poscompiler.core.service;

public interface XmlMarshaller<T> {
    void marshal(T data, String xsdPath, String outputPath);
}
