package org.poscompiler.commercialhierarchy.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * JAXB root element for a batch of merchandise management group XML records.
 * <p>Wraps a list of {@link EnactorMmGroupXML} elements under a {@code <Batch>} root
 * in the {@code http://www.enactor.com/retail} namespace.</p>
 */
@Getter
@Setter
@XmlRootElement(name = "Batch", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class CommercialHierarchyBatch {
    @XmlElement(name = "mmGroup", namespace = "http://www.enactor.com/retail")
    private List<EnactorMmGroupXML> batches;
}
