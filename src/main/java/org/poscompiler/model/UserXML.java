package org.poscompiler.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import lombok.Data;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Data
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(propOrder = {
        "dateTimeActivated",
        "dateTimeDeactivated",
        "disabled",
        "disallowMultiLocationSignOn",
        "cardSignOnOnly",
        "skipPasswordIfCard",
        "displayName",
        "employeeId",
        "inactivityDelay",
        "maintenanceInactivityDelay",
        "localeId",
        "locationId",
        "password",
        "passwordExpiryTime",
        "passwordLastChanged",
        "forceChangePassword",
        "roleId",
        "address",
        "userId",
        "userName",
        "templateKey",
        "isTemplate",
        "emailAddress",
        "emailPassword"
})
public class UserXML {

    private static final String NS = "http://www.enactor.com/retail";

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(namespace = NS)
    private LocalDateTime dateTimeActivated;

    @XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(namespace = NS)
    private LocalDateTime dateTimeDeactivated;

    @XmlElement(namespace = NS)
    private Boolean disabled;

    @XmlElement(namespace = NS)
    private Boolean disallowMultiLocationSignOn;

    @XmlElement(namespace = NS)
    private Boolean cardSignOnOnly;

    @XmlElement(namespace = NS)
    private Boolean skipPasswordIfCard;

    @XmlElement(namespace = NS)
    private String displayName;

    @XmlElement(namespace = NS)
    private String employeeId;

    @XmlElement(namespace = NS)
    private Integer inactivityDelay;

    @XmlElement(namespace = NS)
    private Integer maintenanceInactivityDelay;

    @XmlElement(namespace = NS)
    private String localeId;

    @XmlElement(namespace = NS)
    private String locationId;

    @XmlElement(namespace = NS, required = true)
    private String password;

    @XmlElement(namespace = NS)
    private Integer passwordExpiryTime;

    @XmlElement(namespace = NS)
    private LocalDateTime passwordLastChanged;

    @XmlElement(namespace = NS)
    private Boolean forceChangePassword;

    @XmlElement(name = "roleId", namespace = NS)
    private List<UserRoleXML> roleId;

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
    private String emailAddress;

    @XmlElement(namespace = NS)
    private String emailPassword;

    public UserXML() {
        this.dateTimeActivated = LocalDateTime.now();
        this.isTemplate = false;
    }
}