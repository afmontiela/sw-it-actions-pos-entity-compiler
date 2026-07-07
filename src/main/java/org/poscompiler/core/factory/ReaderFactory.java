package org.poscompiler.core.factory;

import org.poscompiler.exchangerate.dto.ExchangeRateDTO;
import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.core.service.TxtReader;
import org.poscompiler.core.service.impl.TxtReaderBufferedImpl;

/**
 * Factory for text file readers.
 * <p>
 * Creates pre-configured {@link TxtReader} instances for different
 * input file formats.
 * </p>
 */
public class ReaderFactory {
    /**
     * Creates a pre-configured {@link TxtReader} for store DAT files.
     * <p>
     * Uses pipe ({@code |}) as delimiter, skips header, expects 20 fields.
     * </p>
     *
     * @return a configured {@link TxtReader} for {@link LayoutTiendaDTO}
     */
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

    public static TxtReader<ExchangeRateDTO> createLayoutExchangeRateReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> {
                    ExchangeRateDTO dto = ExchangeRateDTO.builder()
                            .currencyCode(fields[0].replace("\"", ""))
                            .rate(fields[1].replace("\"", ""))
                            .unit(fields[2].replace("\"", ""))
                            .build();
                    return dto;
                },
                false, 3, ","
        );
    }
}