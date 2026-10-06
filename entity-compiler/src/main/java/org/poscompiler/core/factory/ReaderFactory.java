package org.poscompiler.core.factory;

import org.poscompiler.commercialhierarchy.dto.CommercialHierarchyDatDTO;
import org.poscompiler.employees.dto.EmployeeDTO;
import org.poscompiler.exchangerate.dto.ExchangeRateDatDTO;
import org.poscompiler.letters.dto.LetterGroupDatDTO;
import org.poscompiler.store.dto.StoreDatDTO;
import org.poscompiler.subbrands.dto.SubbrandsDatDTO;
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
     * @return a configured {@link TxtReader} for {@link StoreDatDTO}
     */
    public static TxtReader<StoreDatDTO> createLayoutTiendaReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> {
                    StoreDatDTO dto = StoreDatDTO.builder()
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

    /**
     * Creates a pre-configured {@link TxtReader} for commercial hierarchy DAT files.
     * <p>
     * Uses pipe ({@code |}) as delimiter, skips header, expects 6 fields
     * (direccion, descDireccion, seccion, denominacionClase, grupoArt, denomGrArtic).
     * </p>
     *
     * @return a configured {@link TxtReader} for {@link CommercialHierarchyDatDTO}
     */
    public static TxtReader<CommercialHierarchyDatDTO> createLayoutMmGroupReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> CommercialHierarchyDatDTO.builder()
                        .direccion(fields[0])
                        .descDireccion(fields[1])
                        .seccion(fields[2])
                        .denominacionClase(fields[3])
                        .grupoArt(fields[4])
                        .denomGrArtic(fields[5])
                        .build(),
                true, 6, "\\|"
        );
    }

    /**
     * Creates a pre-configured {@link TxtReader} for letter group DAT files.
     * <p>
     * Uses pipe ({@code |}) as delimiter, expects 2 fields
     * (code, description) with no header row.
     * </p>
     *
     * @return a configured {@link TxtReader} for {@link LetterGroupDatDTO}
     */
    public static TxtReader<LetterGroupDatDTO> createLayoutLetterReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> LetterGroupDatDTO.builder()
                        .code(fields[0])
                        .description(fields[1])
                        .build(),
                false, 2, "\\|"
        );
    }

    public static TxtReader<ExchangeRateDatDTO> createLayoutExchangeRateReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> {
                    ExchangeRateDatDTO dto = ExchangeRateDatDTO.builder()
                            .currencyCode(fields[0].replace("\"", ""))
                            .rate(fields[1].replace("\"", ""))
                            .unit(fields[2].replace("\"", ""))
                            .build();
                    return dto;
                },
                false, 3, ","
        );
    }

    public static TxtReader<EmployeeDTO> createLayoutEmployeeReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> EmployeeDTO.builder()
                        .idEmployee(fields[0].trim())
                        .forename(fields[1].trim())
                        .surname(fields[2].trim())
                        .build(),
                false, 3, "\\|"
        );
    }

    public static TxtReader<SubbrandsDatDTO> createLayoutSubbrandReader() {
        return new TxtReaderBufferedImpl<>(
                fields -> SubbrandsDatDTO.builder()
                        .brandId(fields[0].trim())
                        .brandName(fields[1].trim())
                        .build(),
                false, 2, "\\|"
        );
    }
}