package org.poscompiler.letters.mapper;

import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.letters.binding.EnactorLetterGroup;
import org.poscompiler.letters.dto.LetterGroupDatDTO;

import java.time.LocalDateTime;

public class LetterGroupDatRecordMapper implements Mapper<LetterGroupDatDTO, EnactorLetterGroup> {

    @Override
    public EnactorLetterGroup mapToXML(LetterGroupDatDTO record) {
        return EnactorLetterGroup.builder()
                .groupId(record.getCode())
                .groupTypeId("productGroup")
                .groupHierarchyId("LIV_LETRAS")
                .level(1)
                .level1GroupId("LIV_LETRAS")
                .name(record.getDescription())
                .localisedName(EnactorLetterGroup.LocalisedName.builder()
                        .string(EnactorLetterGroup.CoreString.builder()
                                .country("MX")
                                .language("es")
                                .variant("")
                                .value(record.getDescription())
                                .build())
                        .build())
                .lastUpdated(LocalDateTime.now())
                .build();
    }
}
