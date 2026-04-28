package org.poscompiler.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import lombok.Setter;

@Setter
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(propOrder = {
        "surname",
        "forename",
        "title",
        "sex"
})
public class UserNameXml {
    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String surname;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String forename;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String title;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String sex;

}
