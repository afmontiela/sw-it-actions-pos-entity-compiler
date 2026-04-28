package org.poscompiler.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@XmlRootElement(name = "Batch", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class UserBatch {

    @XmlElement(name = "user", namespace = "http://www.enactor.com/retail")
    private List<UserXML> users;

    public UserBatch() {}
    public UserBatch(List<UserXML> users) {
        this.users = users;
    }
}