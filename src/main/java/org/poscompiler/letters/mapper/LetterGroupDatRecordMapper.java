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
                .groupHierarchyId("LIV_LETRAS_ENTITY")
                .level(2)
                .level10GroupId("")
                .level1GroupId("LIV_LETRAS_ENTITY")
                .level2GroupId(record.getCode())
                .level3GroupId("")
                .level4GroupId("")
                .level5GroupId("")
                .level6GroupId("")
                .level7GroupId("")
                .level8GroupId("")
                .level9GroupId("")
                .name(record.getDescription())
                .localisedName(EnactorLetterGroup.LocalisedName.builder()
                        .string(EnactorLetterGroup.CoreString.builder()
                                .country("MX")
                                .language("es")
                                .value(record.getDescription())
                                .build())
                        .build())
                .variantGroupTypeId("region")
                .variantGroupId("All")
                .variantGroupHierarchyId("All")
                .variantLevel(1)
                .build();
    }
}
