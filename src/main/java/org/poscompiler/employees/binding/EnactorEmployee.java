package org.poscompiler.employees.binding;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Value;

import java.math.BigDecimal;

@Value
@AllArgsConstructor
@NoArgsConstructor(force = true)
@XmlRootElement(name = "employee", namespace = "http://www.enactor.com/retail")
@XmlAccessorType(XmlAccessType.FIELD)
public class EnactorEmployee {

    @XmlElement(name = "employeeId", namespace = "http://www.enactor.com/retail")
    String employeeId;

    @XmlElement(name = "employeeName", namespace = "http://www.enactor.com/retail")
    EmployeeName employeeName;

    @XmlElement(name = "address", namespace = "http://www.enactor.com/retail")
    Address address;

    @XmlElement(name = "employeeDiscount", namespace = "http://www.enactor.com/retail")
    BigDecimal employeeDiscount;

    @XmlElement(name = "employeeAllowanceDiscount", namespace = "http://www.enactor.com/retail")
    BigDecimal employeeAllowanceDiscount;

    @XmlElement(name = "employeeDiscountAllowance", namespace = "http://www.enactor.com/retail")
    BigDecimal employeeDiscountAllowance;

    @XmlElement(name = "automaticEmployeeSale", namespace = "http://www.enactor.com/retail")
    Boolean automaticEmployeeSale;

    @XmlElement(name = "imageUrl", namespace = "http://www.enactor.com/retail")
    String imageUrl;

    @XmlElement(name = "externalReference", namespace = "http://www.enactor.com/retail")
    String externalReference;

    public static EnactorEmployeeBuilder builder() {
        return new EnactorEmployeeBuilder();
    }

    public static class EnactorEmployeeBuilder {
        private String employeeId;
        private String surname;
        private String forename;
        private EmployeeName employeeName;
        private String countryCodeId;
        private String typeId;
        private Boolean isTemplate;
        private Address address;
        private BigDecimal employeeDiscount;
        private BigDecimal employeeAllowanceDiscount;
        private BigDecimal employeeDiscountAllowance;
        private Boolean automaticEmployeeSale;
        private String imageUrl;
        private String externalReference;

        public EnactorEmployeeBuilder employeeId(String employeeId) {
            this.employeeId = employeeId;
            return this;
        }

        public EnactorEmployeeBuilder surname(String surname) {
            this.surname = surname;
            return this;
        }

        public EnactorEmployeeBuilder forename(String forename) {
            this.forename = forename;
            return this;
        }

        public EnactorEmployeeBuilder employeeName(String surname, String forename) {
            this.employeeName = new EmployeeName(surname, forename);
            return this;
        }

        public EnactorEmployeeBuilder countryCodeId(String countryCodeId) {
            this.countryCodeId = countryCodeId;
            return this;
        }

        public EnactorEmployeeBuilder typeId(String typeId) {
            this.typeId = typeId;
            return this;
        }

        public EnactorEmployeeBuilder isTemplate(Boolean isTemplate) {
            this.isTemplate = isTemplate;
            return this;
        }

        public EnactorEmployeeBuilder address(String countryCodeId, String typeId, Boolean isTemplate) {
            this.address = new Address(countryCodeId, typeId, isTemplate);
            return this;
        }

        public EnactorEmployeeBuilder employeeDiscount(BigDecimal employeeDiscount) {
            this.employeeDiscount = employeeDiscount;
            return this;
        }

        public EnactorEmployeeBuilder employeeAllowanceDiscount(BigDecimal employeeAllowanceDiscount) {
            this.employeeAllowanceDiscount = employeeAllowanceDiscount;
            return this;
        }

        public EnactorEmployeeBuilder employeeDiscountAllowance(BigDecimal employeeDiscountAllowance) {
            this.employeeDiscountAllowance = employeeDiscountAllowance;
            return this;
        }

        public EnactorEmployeeBuilder automaticEmployeeSale(Boolean automaticEmployeeSale) {
            this.automaticEmployeeSale = automaticEmployeeSale;
            return this;
        }

        public EnactorEmployeeBuilder imageUrl(String imageUrl) {
            this.imageUrl = imageUrl;
            return this;
        }

        public EnactorEmployeeBuilder externalReference(String externalReference) {
            this.externalReference = externalReference;
            return this;
        }

        public EnactorEmployee build() {
            if (this.employeeName == null && (surname != null || forename != null)) {
                this.employeeName = new EmployeeName(surname, forename);
            }
            if (this.address == null && (countryCodeId != null || typeId != null || isTemplate != null)) {
                this.address = new Address(countryCodeId, typeId, isTemplate);
            }
            return new EnactorEmployee(
                    employeeId, employeeName, address, employeeDiscount,
                    employeeAllowanceDiscount, employeeDiscountAllowance,
                    automaticEmployeeSale, imageUrl, externalReference
            );
        }
    }

    @Value
    @AllArgsConstructor
    @NoArgsConstructor(force = true)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class EmployeeName {

        @XmlElement(name = "surname", namespace = "http://www.enactor.com/retail")
        String surname;

        @XmlElement(name = "forename", namespace = "http://www.enactor.com/retail")
        String forename;
    }

    @Value
    @AllArgsConstructor
    @NoArgsConstructor(force = true)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class Address {

        @XmlElement(name = "countryCodeId", namespace = "http://www.enactor.com/retail")
        String countryCodeId;

        @XmlElement(name = "typeId", namespace = "http://www.enactor.com/retail")
        String typeId;

        @XmlElement(name = "isTemplate", namespace = "http://www.enactor.com/retail")
        Boolean isTemplate;
    }
}
