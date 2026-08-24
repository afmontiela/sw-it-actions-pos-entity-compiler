package org.poscompiler.employees.dto;

import lombok.*;

import java.math.BigDecimal;

@Setter
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class EmployeeDTO {
    private String idEmployee;
    private String surname;
    private String forename;
    private String countryCodeId;
    private String typeId;
    private Boolean isTemplate;
    private BigDecimal employeeDiscount;
    private BigDecimal employeeAllowanceDiscount;
    private BigDecimal employeeDiscountAllowance;
    private Boolean automaticEmployeeSale;
    private String imageUrl;
    private String externalReference;
}
