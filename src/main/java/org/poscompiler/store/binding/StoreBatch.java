package org.poscompiler.store.binding;

import jakarta.xml.bind.annotation.*;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@XmlRootElement(name = "Batch", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class StoreBatch {
    @XmlElement(name = "store", namespace = "http://www.enactor.com/retail")
    private List<StoreXML> batches;
}
