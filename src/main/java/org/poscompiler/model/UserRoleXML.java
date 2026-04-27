package org.poscompiler.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import lombok.Data;

@Data
@XmlAccessorType(XmlAccessType.FIELD)
public class UserRoleXML {
    @XmlElement(namespace = "http://www.enactor.com/retail", required = true)
    private String roleId;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String regionId;
}