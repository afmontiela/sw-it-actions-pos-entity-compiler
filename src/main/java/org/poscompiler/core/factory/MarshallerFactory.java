package org.poscompiler.core.factory;

import org.poscompiler.store.binding.StoreBatch;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.core.service.XmlMarshaller;
import org.poscompiler.core.service.impl.JaxbXmlMarshaller;

public class MarshallerFactory {
    public static XmlMarshaller<UserBatch> createUserMarshaller() {
        return new JaxbXmlMarshaller<>(UserBatch.class);
    }

    public static XmlMarshaller<StoreBatch> createStoreMarshaller() {
        return new JaxbXmlMarshaller<>(StoreBatch.class);
    }
}
