package org.poscompiler.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.constants.Constants;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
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

    //@XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(namespace = NS)
    private String dateTimeActivated;

    //@XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(namespace = NS)
    private String dateTimeDeactivated;

    @XmlElement(namespace = NS)
    private String disabled;

    @XmlElement(namespace = NS)
    private String disallowMultiLocationSignOn;

    @XmlElement(namespace = NS)
    private String cardSignOnOnly;

    @XmlElement(namespace = NS)
    private String skipPasswordIfCard;

    @XmlElement(namespace = NS)
    private String displayName;

    @XmlElement(namespace = NS)
    private String employeeId;

    @XmlElement(namespace = NS)
    private String inactivityDelay;

    @XmlElement(namespace = NS)
    private String maintenanceInactivityDelay;

    @XmlElement(namespace = NS)
    private String localeId;

    @XmlElement(namespace = NS)
    private String locationId;

    @XmlElement(namespace = NS, required = true)
    private String password;

    @XmlElement(namespace = NS)
    private String passwordExpiryTime;

    //@XmlJavaTypeAdapter(LocalDateTimeAdapter.class)
    @XmlElement(namespace = NS)
    private String passwordLastChanged;

    @XmlElement(namespace = NS)
    private String forceChangePassword;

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
    private String isTemplate;

    @XmlElement(namespace = NS)
    private String emailAddress;

    @XmlElement(namespace = NS)
    private String emailPassword;

    public UserXML() {
        this.dateTimeActivated = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.dateTimeDeactivated = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.disabled = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.disallowMultiLocationSignOn = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.cardSignOnOnly = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.skipPasswordIfCard = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.displayName = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.employeeId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.inactivityDelay = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.maintenanceInactivityDelay = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.localeId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.locationId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.password = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.passwordExpiryTime = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.passwordLastChanged = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.forceChangePassword = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;

        // Inicialización de colecciones y objetos anidados para evitar Nulls
        this.roleId = new java.util.ArrayList<>();
        this.address = new AddressXML();
        this.userName = new UserNameXml();

        this.userId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.templateKey = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.isTemplate = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;;
        this.emailAddress = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        this.emailPassword = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
    }
}