package org.poscompiler.user.binding;

import jakarta.xml.bind.annotation.*;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.core.LocalDateTimeAdapter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JAXB binding representing a POS user XML element.
 * <p>Maps all user fields including credentials, address, time periods, and profile template
 * to namespace-qualified XML elements.</p>
 */
@Getter
@Setter
@XmlRootElement(name = "user", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(propOrder = {
        "dateTimeActivated",
        "passwordLastChanged",
        "displayName",
        "employeeId",
        "locationId",
        "password",
        "forceChangePassword",
        "shortId",
        "address",
        "userId",
        "timePeriod",
        "userName",
        "templateKey",
        "isTemplate",
        "emailAccountName",
        "emailAddress",
        "emailPassword",
})
public class EnactorUserXML {

    private static final String NS = "http://www.enactor.com/retail";

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(namespace = NS)
    private LocalDateTime dateTimeActivated;

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(namespace = NS)
    private LocalDateTime passwordLastChanged;

    @XmlElement(namespace = NS)
    private String displayName;

    @XmlElement(namespace = NS)
    private String employeeId;

    @XmlElement(namespace = NS)
    private String locationId;

    @XmlElement(namespace = NS)
    private String password;

    @XmlElement(namespace = NS)
    private boolean forceChangePassword;

    @XmlElement(namespace = NS)
    private String shortId;

    @XmlElement(name = "address", namespace = NS, required = true)
    private AddressXML address;

    @XmlElement(namespace = NS, required = true)
    private String userId;

    @XmlElement(name = "userName", namespace = NS)
    private UserNameXml userName;

    @XmlElement(namespace = NS)
    private String templateKey;

    @XmlElement(namespace = NS, required = true)
    private boolean isTemplate;

    @XmlElement(namespace = NS)
    private String emailAccountName;

    @XmlElement(namespace = NS)
    private String emailAddress;

    @XmlElement(namespace = NS)
    private String emailPassword;

    @XmlElement(name = "timePeriod", namespace = NS)
    private List<TimePeriodXML> timePeriod;

    public EnactorUserXML() {
        this.address = new AddressXML();
        this.userName = new UserNameXml();
        this.timePeriod = new ArrayList<>();
    }
}