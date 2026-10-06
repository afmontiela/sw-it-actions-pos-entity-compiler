package org.poscompiler.letters.dto;

import lombok.*;

@Setter
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class LetterGroupDatDTO {
    private String code;
    private String description;
}
