package org.poscompiler.employees.mapper;

import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.employees.binding.EnactorEmployee;
import org.poscompiler.employees.dto.EmployeeDTO;

public class EmployeeRecordMapper implements Mapper<EmployeeDTO, EnactorEmployee> {
    @Override
    public EnactorEmployee mapToXML(EmployeeDTO record) {
        return EnactorEmployee.builder()
                .employeeId(record.getIdEmployee())
                .surname(record.getSurname())
                .forename(record.getForename())
                .countryCodeId(record.getCountryCodeId())
                .typeId(record.getTypeId())
                .isTemplate(record.getIsTemplate())
                .employeeDiscount(record.getEmployeeDiscount())
                .employeeAllowanceDiscount(record.getEmployeeAllowanceDiscount())
                .employeeDiscountAllowance(record.getEmployeeDiscountAllowance())
                .automaticEmployeeSale(record.getAutomaticEmployeeSale())
                .imageUrl(record.getImageUrl())
                .externalReference(record.getExternalReference())
                .build();
    }
}
