package org.poscompiler.commercialhierarchy.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlValue;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.poscompiler.core.LocalDateTimeAdapter;

import java.time.LocalDateTime;

/**
 * JAXB binding representing an mmGroup XML element for the Enactor API.
 * <p>Maps Merchandise Management Group fields to namespace-qualified
 * XML elements under the {@code http://www.enactor.com/retail} namespace.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@XmlAccessorType(XmlAccessType.FIELD)
@XmlRootElement(name = "mmGroup", namespace = "http://www.enactor.com/retail")
public class EnactorMmGroupXML {

    @XmlElement(name = "groupId", namespace = "http://www.enactor.com/retail")
    private String groupId;

    @XmlElement(name = "groupTypeId", namespace = "http://www.enactor.com/retail")
    private String groupTypeId;

    @XmlElement(name = "groupHierarchyId", namespace = "http://www.enactor.com/retail")
    private String groupHierarchyId;

    @XmlElement(name = "level", namespace = "http://www.enactor.com/retail")
    private String level;

    @XmlElement(name = "level10GroupId", namespace = "http://www.enactor.com/retail")
    private String level10GroupId;

    @XmlElement(name = "level1GroupId", namespace = "http://www.enactor.com/retail")
    private String level1GroupId;

    @XmlElement(name = "level2GroupId", namespace = "http://www.enactor.com/retail")
    private String level2GroupId;

    @XmlElement(name = "level3GroupId", namespace = "http://www.enactor.com/retail")
    private String level3GroupId;

    @XmlElement(name = "level4GroupId", namespace = "http://www.enactor.com/retail")
    private String level4GroupId;

    @XmlElement(name = "level5GroupId", namespace = "http://www.enactor.com/retail")
    private String level5GroupId;

    @XmlElement(name = "level6GroupId", namespace = "http://www.enactor.com/retail")
    private String level6GroupId;

    @XmlElement(name = "level7GroupId", namespace = "http://www.enactor.com/retail")
    private String level7GroupId;

    @XmlElement(name = "level8GroupId", namespace = "http://www.enactor.com/retail")
    private String level8GroupId;

    @XmlElement(name = "level9GroupId", namespace = "http://www.enactor.com/retail")
    private String level9GroupId;

    @XmlElement(name = "name", namespace = "http://www.enactor.com/retail")
    private String name;

    @XmlElement(name = "localisedName", namespace = "http://www.enactor.com/retail")
    private LocalisedName localisedName;

    @XmlElement(name = "variantGroupId", namespace = "http://www.enactor.com/retail")
    private String variantGroupId;

    @XmlElement(name = "variantGroupTypeId", namespace = "http://www.enactor.com/retail")
    private String variantGroupTypeId;

    @XmlElement(name = "variantGroupHierarchyId", namespace = "http://www.enactor.com/retail")
    private String variantGroupHierarchyId;

    @XmlElement(name = "variantLevel", namespace = "http://www.enactor.com/retail")
    private String variantLevel;

    @XmlElement(name = "externalReferenceId", namespace = "http://www.enactor.com/retail")
    private String externalReferenceId;

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(name = "lastUpdated", namespace = "http://www.enactor.com/retail")
    private LocalDateTime lastUpdated;

    @XmlElement(name = "allowPriceEntry", namespace = "http://www.enactor.com/retail")
    private Boolean allowPriceEntry;

    @XmlElement(name = "concession", namespace = "http://www.enactor.com/retail")
    private Boolean concession;

    @XmlElement(name = "forceMessageAcknowledgement", namespace = "http://www.enactor.com/retail")
    private Boolean forceMessageAcknowledgement;

    @XmlElement(name = "operatorMessage", namespace = "http://www.enactor.com/retail")
    private String operatorMessage;

    @XmlElement(name = "quantityEntry", namespace = "http://www.enactor.com/retail")
    private Boolean quantityEntry;

    @XmlElement(name = "receiptMessage", namespace = "http://www.enactor.com/retail")
    private String receiptMessage;

    @XmlElement(name = "exportWarningMessage", namespace = "http://www.enactor.com/retail")
    private String exportWarningMessage;

    @XmlElement(name = "fasciaId", namespace = "http://www.enactor.com/retail")
    private FasciaId fasciaId;


    @Getter
    @Setter
    @NoArgsConstructor
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class LocalisedName {
        @XmlElement(name = "string", namespace = "http://www.enactor.com/core")
        private CoreString coreString;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class CoreString {
        @XmlAttribute(name = "variant")
        private String variant;

        @XmlAttribute(name = "language")
        private String language;

        @XmlAttribute(name = "country")
        private String country;

        @XmlValue
        private String value;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class FasciaId {
        @XmlAttribute(name = "groupTypeId")
        private String groupTypeId;

        @XmlValue
        private String value;
    }
}