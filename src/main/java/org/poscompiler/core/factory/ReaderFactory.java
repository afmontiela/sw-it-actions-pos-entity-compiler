package org.poscompiler.core.factory;

import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.core.service.TxtReader;
import org.poscompiler.core.service.impl.TxtReaderBufferedImpl;

public class ReaderFactory {
    public static TxtReader<LayoutTiendaDTO> createLayoutTiendaReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> {
                    LayoutTiendaDTO dto = LayoutTiendaDTO.builder()
                            .banner(fields[0])
                            .retailerLocationDisplayName(fields[1])
                            .storeNumber(fields[2])
                            .locationType(fields[3])
                            .nodeType(fields[4])
                            .address(fields[5])
                            .city(fields[6])
                            .state(fields[7])
                            .postalCode(fields[8])
                            .build();
                    return dto;
                },
                true, 20, "\\|"
        );
    }
}