package org.poscompiler.store.binding;

import jakarta.xml.bind.annotation.*;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * JAXB root element for a batch of store XML records.
 * <p>Wraps a list of {@link EnactorStoreXML} elements under a {@code <Batch>} root.</p>
 */
@Getter
@Setter
@XmlRootElement(name = "Batch", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class StoreBatch {
    @XmlElement(name = "store", namespace = "http://www.enactor.com/retail")
    private List<EnactorStoreXML> batches;
}
