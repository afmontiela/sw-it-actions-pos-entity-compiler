package org.poscompiler.core.factory;

import org.poscompiler.commercialhierarchy.binding.CommercialHierarchyBatch;
import org.poscompiler.employees.binding.EmployeeBatch;
import org.poscompiler.exchangerate.binding.ExchangeRateBatch;
import org.poscompiler.letters.binding.LetterGroupBatch;
import org.poscompiler.store.binding.StoreBatch;
import org.poscompiler.subbrands.binding.BrandBatch;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.core.service.XmlMarshaller;
import org.poscompiler.core.service.impl.JaxbXmlMarshaller;

/**
 * Factory for JAXB marshallers.
 * <p>
 * Centralizes the creation of {@link JaxbXmlMarshaller} for each
 * batch type (users, stores, exchange rates, commercial hierarchy,
 * and letters).
 * </p>
 */
public class MarshallerFactory {
    /**
     * @return a {@link JaxbXmlMarshaller} for {@link UserBatch}
     */
    public static XmlMarshaller<UserBatch> createUserMarshaller() {
        return new JaxbXmlMarshaller<>(UserBatch.class);
    }

    /**
     * @return a {@link JaxbXmlMarshaller} for {@link StoreBatch}
     */
    public static XmlMarshaller<StoreBatch> createStoreMarshaller() {
        return new JaxbXmlMarshaller<>(StoreBatch.class);
    }

    public static XmlMarshaller<ExchangeRateBatch> createExchangeMarshaller() {
        return new JaxbXmlMarshaller<>(ExchangeRateBatch.class);
    }

    public static XmlMarshaller<CommercialHierarchyBatch> createMmGroupMarshaller() {
        return new JaxbXmlMarshaller<>(CommercialHierarchyBatch.class);
    }

    public static XmlMarshaller<LetterGroupBatch> createLetterGroupMarshaller() {
        return new JaxbXmlMarshaller<>(LetterGroupBatch.class);
    }

    public static XmlMarshaller<EmployeeBatch> createEmployeeMarshaller() {
        return new JaxbXmlMarshaller<>(EmployeeBatch.class);
    }

    public static XmlMarshaller<BrandBatch> createBrandMarshaller() {
        return new JaxbXmlMarshaller<>(BrandBatch.class);
    }
}
