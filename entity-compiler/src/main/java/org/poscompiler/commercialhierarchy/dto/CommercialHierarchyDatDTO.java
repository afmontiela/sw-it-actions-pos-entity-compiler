package org.poscompiler.commercialhierarchy.dto;

import lombok.*;

@Setter
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class CommercialHierarchyDatDTO {
    private String direccion;
    private String descDireccion;
    private String seccion;
    private String denominacionClase;
    private String grupoArt;
    private String denomGrArtic;
}
