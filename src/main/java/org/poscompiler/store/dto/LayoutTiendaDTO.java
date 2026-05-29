package org.poscompiler.store.dto;

import lombok.*;

/**
 * DTO representing a raw store record parsed from a TXT/DAT layout file.
 * <p>Contains location, address, and classification fields extracted from the input file.</p>
 */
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
