package org.poscompiler.user.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.core.Constants;

@Setter
@Getter
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(propOrder = {
        "surname",
})
public class UserNameXml {
    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String surname;

    public UserNameXml() {
        surname = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
    }
}
