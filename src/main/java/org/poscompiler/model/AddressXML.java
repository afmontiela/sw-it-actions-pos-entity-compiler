package org.poscompiler.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import lombok.Setter;

@Setter
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(propOrder = {
        "countryCodeId", // El XSD dice countryCodeId, antes tenías countryCode
        "typeId",
        "email",
        "mobilePhone",
        "postCode",
        "town",
        "isTemplate"
})
public class AddressXML {
    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String countryCodeId;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String typeId;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String email;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String mobilePhone;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String postCode;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String town;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private boolean isTemplate;
}