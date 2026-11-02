package org.poscompiler.suppliers.dto;

import lombok.*;

@Setter
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class SupplierDatDTO {
    private String supplierId;
    private String supplierName;
}
