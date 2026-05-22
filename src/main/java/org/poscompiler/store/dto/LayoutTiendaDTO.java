package org.poscompiler.store.dto;

import lombok.*;

@Setter
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class LayoutTiendaDTO {
    private String banner;
    private String retailerLocationDisplayName;
    private String storeNumber;
    private String locationType;
    private String nodeType;
    private String address;
    private String city;
    private String state;
    private String postalCode;
}
