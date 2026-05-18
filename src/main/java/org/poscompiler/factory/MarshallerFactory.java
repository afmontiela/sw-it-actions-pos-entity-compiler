package org.poscompiler.factory;

import org.poscompiler.model.StoreBatch;
import org.poscompiler.model.UserBatch;
import org.poscompiler.service.XmlMarshaller;
import org.poscompiler.service.impl.JaxbXmlMarshaller;

public class MarshallerFactory {
    public static XmlMarshaller<UserBatch> createUserMarshaller() {
        return new JaxbXmlMarshaller<>(UserBatch.class);
    }

    public static XmlMarshaller<StoreBatch> createStoreMarshaller() {
        return new JaxbXmlMarshaller<>(StoreBatch.class);
    }
}
