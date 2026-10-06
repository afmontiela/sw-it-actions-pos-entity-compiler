package org.poscompiler.user.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import lombok.Getter;
import lombok.Setter;

/**
 * JAXB binding representing a time period element within a user schedule.
 * <p>Maps to the {@code core} namespace with a day-of-week identifier.</p>
 */
@Getter
@Setter
@XmlAccessorType(XmlAccessType.FIELD)
public class TimePeriodXML {

    @XmlElement(name = "dayOfWeek", namespace = "http://www.enactor.com/core")
    private String dayOfWeek;

    public TimePeriodXML() {}

    public TimePeriodXML(String day) {
        this.dayOfWeek = day;
    }
}