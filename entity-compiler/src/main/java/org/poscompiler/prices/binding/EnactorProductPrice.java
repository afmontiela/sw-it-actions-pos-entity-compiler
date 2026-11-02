package org.poscompiler.prices.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import jakarta.xml.bind.annotation.XmlValue;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * JAXB binding representing a product price XML element for the Enactor API.
 * <p>Maps product pricing fields (productId, locationId, priceGroupId, rates, dates) to
 * namespace-qualified XML elements under the {@code http://www.enactor.com/retail} namespace.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "productPrice", namespace = "http://www.enactor.com/retail")
public class EnactorProductPrice {

    @XmlElement(name = "productId", namespace = "http://www.enactor.com/retail")
    private String productId;

    @XmlElement(name = "locationId", namespace = "http://www.enactor.com/retail")
    private String locationId;

    @XmlElement(name = "priceGroupId", namespace = "http://www.enactor.com/retail")
    private PriceGroupIdXML priceGroupId;

    @XmlElement(name = "currencyId", namespace = "http://www.enactor.com/retail")
    private String currencyId;

    @XmlJavaTypeAdapter(LocalDateTimeOffsetAdapter.class)
    @XmlElement(name = "startDate", namespace = "http://www.enactor.com/retail")
    private LocalDateTime startDate;

    @XmlJavaTypeAdapter(LocalDateTimeOffsetAdapter.class)
    @XmlElement(name = "endDate", namespace = "http://www.enactor.com/retail")
    private LocalDateTime endDate;

    @XmlElement(name = "priceType", namespace = "http://www.enactor.com/retail")
    private String priceType;

    @XmlElement(name = "priceContext", namespace = "http://www.enactor.com/retail")
    private String priceContext;

    @XmlElement(name = "price", namespace = "http://www.enactor.com/retail")
    private String price;

    @XmlElement(name = "pricingMethod", namespace = "http://www.enactor.com/retail")
    private String pricingMethod;

    @XmlElement(name = "equivalentMeasureSystemId", namespace = "http://www.enactor.com/retail")
    private String equivalentMeasureSystemId;

    @XmlElement(name = "equivalentUnitOfMeasureId", namespace = "http://www.enactor.com/retail")
    private String equivalentUnitOfMeasureId;

    @XmlElement(name = "equivalentPrice", namespace = "http://www.enactor.com/retail")
    private String equivalentPrice;

    @XmlElement(name = "roundingRuleId", namespace = "http://www.enactor.com/retail")
    private String roundingRuleId;

    @XmlElement(name = "externalReference", namespace = "http://www.enactor.com/retail")
    private String externalReference;

    /**
     * JAXB binding representing a price group identifier element with attributes for Enactor API.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @XmlAccessorType(XmlAccessType.FIELD)
    @XmlType(name = "priceGroupId", namespace = "http://www.enactor.com/retail")
    public static class PriceGroupIdXML {

        @XmlAttribute(name = "variantGroupHierarchyId")
        private String variantGroupHierarchyId;

        @XmlAttribute(name = "variantGroupId")
        private String variantGroupId;

        @XmlAttribute(name = "variantGroupTypeId")
        private String variantGroupTypeId;

        @XmlAttribute(name = "groupHierarchyId")
        private String groupHierarchyId;

        @XmlAttribute(name = "groupTypeId")
        private String groupTypeId;

        @XmlValue
        private String value;
    }
}
