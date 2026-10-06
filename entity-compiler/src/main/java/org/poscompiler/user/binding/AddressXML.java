package org.poscompiler.user.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.core.Constants;

/**
 * JAXB binding representing an address element within a user XML.
 * <p>Contains default placeholder values for country code, type, and template flag.</p>
 */
@Setter
@Getter
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(propOrder = {
        "countryCodeId",
        "typeId",
        "isTemplate"
})
public class AddressXML {
    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String countryCodeId;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String typeId;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private boolean isTemplate;

    public AddressXML() {
        countryCodeId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        typeId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        isTemplate = false;
    }
}