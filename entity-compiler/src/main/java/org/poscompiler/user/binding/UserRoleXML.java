package org.poscompiler.user.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.core.Constants;

/**
 * JAXB binding representing a user role assignment within a {@link EnactorUserXML}.
 * <p>Contains role and region identifiers with namespace-qualified elements.</p>
 */
@Setter
@Getter
@XmlAccessorType(XmlAccessType.FIELD)
public class UserRoleXML {
    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String roleId;

    @XmlElement(namespace = "http://www.enactor.com/retail")
    private String regionId;

    public UserRoleXML() {
        roleId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        regionId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
    }
}