package org.poscompiler.user.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * JAXB root element for a batch of user XML records.
 * <p>Wraps a list of {@link EnactorUserXML} elements under a {@code <Batch>} root.</p>
 */
@Getter
@Setter
@XmlRootElement(name = "Batch", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class UserBatch {
    @XmlElement(name = "user", namespace = "http://www.enactor.com/retail")
    private List<EnactorUserXML> users;
}