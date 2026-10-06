@XmlSchema(
        namespace = "http://www.enactor.com/retail",
        elementFormDefault = XmlNsForm.QUALIFIED,
        xmlns = {
                @XmlNs(prefix = "retail", namespaceURI = "http://www.enactor.com/retail"),
                @XmlNs(prefix = "core",   namespaceURI = "http://www.enactor.com/core"),
                @XmlNs(prefix = "hta",    namespaceURI = "http://docs.oasis-open.org/ns/bpel4people/ws-humantask/api/200803"),
                @XmlNs(prefix = "htd",    namespaceURI = "http://docs.oasis-open.org/ns/bpel4people/ws-humantask/200803"),
                @XmlNs(prefix = "htt",    namespaceURI = "http://docs.oasis-open.org/ns/bpel4people/ws-humantask/types/200803"),
                @XmlNs(prefix = "ns13",   namespaceURI = "http://www.enactor.com/retail/storedRestaurantSaleTransaction/service"),
                @XmlNs(prefix = "ns14",   namespaceURI = "http://www.enactor.com/crm/customerLoyalty/service"),
                @XmlNs(prefix = "ns15",   namespaceURI = "http://www.enactor.com/retail/restaurantTableStatus/service"),
                @XmlNs(prefix = "ns4",    namespaceURI = "http://www.enactor.com/crm"),
                @XmlNs(prefix = "ns5",    namespaceURI = "http://www.enactor.com/addressLookup/service"),
                @XmlNs(prefix = "ns6",    namespaceURI = "https://finanzonline.bmf.gv.at/rkdb"),
                @XmlNs(prefix = "ns8",    namespaceURI = "http://www.enactor.com/retail/storedRetailTransaction/service"),
                @XmlNs(prefix = "ns9",    namespaceURI = "https://finanzonline.bmf.gv.at/fon/ws/session"),
                @XmlNs(prefix = "sref",   namespaceURI = "http://docs.oasis-open.org/wsbpel/2.0/serviceref"),
                @XmlNs(prefix = "tools",  namespaceURI = "http://www.enactor.com/tools"),
                @XmlNs(prefix = "xsi",    namespaceURI = "http://www.w3.org/2001/XMLSchema-instance")
        }
)
package org.poscompiler.core.binding;

import jakarta.xml.bind.annotation.XmlNs;
import jakarta.xml.bind.annotation.XmlNsForm;
import jakarta.xml.bind.annotation.XmlSchema;