package org.poscompiler.subbrands.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlValue;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Value;

@Value
@AllArgsConstructor
@NoArgsConstructor(force = true)
@XmlRootElement(name = "brand", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class EnactorBrand {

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

    public static EnactorBrandBuilder builder() {
        return new EnactorBrandBuilder();
    }

    public static class EnactorBrandBuilder {
        private String groupId;
        private String groupTypeId;
        private String groupHierarchyId;
        private Integer level;
        private String level1GroupId;
        private String level2GroupId;
        private String level3GroupId;
        private String level4GroupId;
        private String level5GroupId;
        private String level6GroupId;
        private String level7GroupId;
        private String level8GroupId;
        private String level9GroupId;
        private String level10GroupId;
        private String name;
        private LocalisedName localisedName;
        private String variantGroupId;
        private String variantGroupTypeId;
        private String variantGroupHierarchyId;
        private Integer variantLevel;

        public EnactorBrandBuilder groupId(String v) { this.groupId = v; return this; }
        public EnactorBrandBuilder groupTypeId(String v) { this.groupTypeId = v; return this; }
        public EnactorBrandBuilder groupHierarchyId(String v) { this.groupHierarchyId = v; return this; }
        public EnactorBrandBuilder level(Integer v) { this.level = v; return this; }
        public EnactorBrandBuilder level1GroupId(String v) { this.level1GroupId = v; return this; }
        public EnactorBrandBuilder level2GroupId(String v) { this.level2GroupId = v; return this; }
        public EnactorBrandBuilder level3GroupId(String v) { this.level3GroupId = v; return this; }
        public EnactorBrandBuilder level4GroupId(String v) { this.level4GroupId = v; return this; }
        public EnactorBrandBuilder level5GroupId(String v) { this.level5GroupId = v; return this; }
        public EnactorBrandBuilder level6GroupId(String v) { this.level6GroupId = v; return this; }
        public EnactorBrandBuilder level7GroupId(String v) { this.level7GroupId = v; return this; }
        public EnactorBrandBuilder level8GroupId(String v) { this.level8GroupId = v; return this; }
        public EnactorBrandBuilder level9GroupId(String v) { this.level9GroupId = v; return this; }
        public EnactorBrandBuilder level10GroupId(String v) { this.level10GroupId = v; return this; }
        public EnactorBrandBuilder name(String v) { this.name = v; return this; }
        public EnactorBrandBuilder localisedName(LocalisedName v) { this.localisedName = v; return this; }
        public EnactorBrandBuilder variantGroupId(String v) { this.variantGroupId = v; return this; }
        public EnactorBrandBuilder variantGroupTypeId(String v) { this.variantGroupTypeId = v; return this; }
        public EnactorBrandBuilder variantGroupHierarchyId(String v) { this.variantGroupHierarchyId = v; return this; }
        public EnactorBrandBuilder variantLevel(Integer v) { this.variantLevel = v; return this; }

        public EnactorBrand build() {
            return new EnactorBrand(
                    groupId, groupTypeId, groupHierarchyId, level,
                    level1GroupId, level2GroupId, level3GroupId, level4GroupId,
                    level5GroupId, level6GroupId, level7GroupId, level8GroupId,
                    level9GroupId, level10GroupId, name, localisedName,
                    variantGroupId, variantGroupTypeId, variantGroupHierarchyId, variantLevel);
        }
    }

    @Value
    @AllArgsConstructor
    @NoArgsConstructor(force = true)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class LocalisedName {

        @XmlElement(name = "string", namespace = "http://www.enactor.com/core")
        CoreString string;
    }

    @Value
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
