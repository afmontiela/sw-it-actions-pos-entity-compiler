package org.poscompiler.suppliers.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlValue;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.Value;
import org.poscompiler.core.LocalDateTimeAdapter;

import java.time.LocalDateTime;
@Value
@Builder(toBuilder = true)
@AllArgsConstructor
@NoArgsConstructor(force = true)
@XmlRootElement(name = "productGroup", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class EnactorSupplierProductGroup {

    @XmlElement(name = "groupId", namespace = "http://www.enactor.com/retail")
    String groupId;

    @XmlElement(name = "groupTypeId", namespace = "http://www.enactor.com/retail")
    String groupTypeId;

    @XmlElement(name = "groupHierarchyId", namespace = "http://www.enactor.com/retail")
    String groupHierarchyId;

    @XmlElement(name = "level", namespace = "http://www.enactor.com/retail")
    Integer level;

    @XmlElement(name = "level1GroupId", namespace = "http://www.enactor.com/retail")
    String level1GroupId;

    @XmlElement(name = "level2GroupId", namespace = "http://www.enactor.com/retail")
    String level2GroupId;

    @XmlElement(name = "level3GroupId", namespace = "http://www.enactor.com/retail")
    String level3GroupId;

    @XmlElement(name = "level4GroupId", namespace = "http://www.enactor.com/retail")
    String level4GroupId;

    @XmlElement(name = "level5GroupId", namespace = "http://www.enactor.com/retail")
    String level5GroupId;

    @XmlElement(name = "level6GroupId", namespace = "http://www.enactor.com/retail")
    String level6GroupId;

    @XmlElement(name = "level7GroupId", namespace = "http://www.enactor.com/retail")
    String level7GroupId;

    @XmlElement(name = "level8GroupId", namespace = "http://www.enactor.com/retail")
    String level8GroupId;

    @XmlElement(name = "level9GroupId", namespace = "http://www.enactor.com/retail")
    String level9GroupId;

    @XmlElement(name = "level10GroupId", namespace = "http://www.enactor.com/retail")
    String level10GroupId;

    @XmlElement(name = "name", namespace = "http://www.enactor.com/retail")
    String name;

    @XmlElement(name = "localisedName", namespace = "http://www.enactor.com/retail")
    LocalisedName localisedName;

    @XmlElement(name = "variantGroupId", namespace = "http://www.enactor.com/retail")
    String variantGroupId;

    @XmlElement(name = "variantGroupTypeId", namespace = "http://www.enactor.com/retail")
    String variantGroupTypeId;

    @XmlElement(name = "variantGroupHierarchyId", namespace = "http://www.enactor.com/retail")
    String variantGroupHierarchyId;

    @XmlElement(name = "variantLevel", namespace = "http://www.enactor.com/retail")
    Integer variantLevel;

    @XmlElement(name = "lastUpdated", namespace = "http://www.enactor.com/retail")
    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    LocalDateTime lastUpdated;

    @Value
    @Builder(toBuilder = true)
    @AllArgsConstructor
    @NoArgsConstructor(force = true)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class LocalisedName {
        @XmlElement(name = "string", namespace = "http://www.enactor.com/core")
        CoreString string;
    }

    @Value
    @Builder(toBuilder = true)
    @AllArgsConstructor
    @NoArgsConstructor(force = true)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class CoreString {

        @XmlAttribute(name = "variant")
        String variant;

        @XmlAttribute(name = "language")
        String language;

        @XmlAttribute(name = "country")
        String country;

        @XmlValue
        String value;
    }
}
