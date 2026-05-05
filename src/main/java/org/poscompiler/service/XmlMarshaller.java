package org.poscompiler.service;

import org.poscompiler.model.UserBatch;

public interface XmlMarshaller {
    void marshal(UserBatch batch, String xsdPath, String outputPath);
}
