package org.poscompiler.store.binding;

import jakarta.xml.bind.annotation.*;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.core.LocalDateTimeAdapter;

import java.time.LocalDateTime;


/**
 * JAXB binding representing a store XML element.
 * <p>Maps all store fields including location, address, operational settings, safe, and template
 * to namespace-qualified XML elements. Contains nested static classes for {@link LocationAddress}
 * and {@link Safe}.</p>
 */
@Getter
@Setter
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "store", namespace = "http://www.enactor.com/retail")
public class EnactorStoreXML {

    @XmlElement(name = "description", namespace = "http://www.enactor.com/retail")
    private String description;

    @XmlElement(name = "locationType", namespace = "http://www.enactor.com/retail")
    private String locationType;

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(name = "startDate", namespace = "http://www.enactor.com/retail")
    private LocalDateTime startDate;

    @XmlElement(name = "locationAddress", namespace = "http://www.enactor.com/retail")
    private LocationAddress locationAddress;

    @XmlElement(name = "locationId", namespace = "http://www.enactor.com/retail")
    private String locationId;

    @XmlElement(name = "isLive", namespace = "http://www.enactor.com/retail")
    private Boolean isLive;

    @XmlElement(name = "customerForwarderSurcharge", namespace = "http://www.enactor.com/retail")
    private Integer customerForwarderSurcharge;

    @XmlElement(name = "templateKey", namespace = "http://www.enactor.com/retail")
    private String templateKey;

    @XmlElement(name = "branchNumber", namespace = "http://www.enactor.com/retail")
    private Integer branchNumber;

    @XmlElement(name = "safe", namespace = "http://www.enactor.com/retail")
    private Safe safe;

    public EnactorStoreXML() {
        this.locationAddress = new LocationAddress();
        this.safe = new Safe();
    }

    // clases internas
    @Getter
    @Setter
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class LocationAddress {
        @XmlElement(name = "organisation", namespace = "http://www.enactor.com/retail")
        private String organisation;

        @XmlElement(name = "phone1", namespace = "http://www.enactor.com/retail")
        private String phone1;

        @XmlElement(name = "street1", namespace = "http://www.enactor.com/retail")
        private String street1;

        @XmlElement(name = "street2", namespace = "http://www.enactor.com/retail")
        private String street2;

        @XmlElement(name = "street3", namespace = "http://www.enactor.com/retail")
        private String street3;
    }

    @Getter
    @Setter
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class Safe {
        @XmlElement(name = "insuranceLimit", namespace = "http://www.enactor.com/retail")
        private Integer insuranceLimit;

        @XmlElement(name = "safeId", namespace = "http://www.enactor.com/retail")
        private String safeId;

        @XmlElement(name = "name", namespace = "http://www.enactor.com/retail")
        private String name;
    }
}