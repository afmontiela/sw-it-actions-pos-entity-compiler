package org.poscompiler.service;

import org.poscompiler.model.UserBatch;

public interface XmlMarshaller<T> {
    void marshal(T data, String xsdPath, String outputPath);
}
