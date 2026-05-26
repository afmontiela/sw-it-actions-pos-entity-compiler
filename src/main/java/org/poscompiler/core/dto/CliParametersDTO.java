package org.poscompiler.core.dto;

import lombok.*;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@ToString
public class CliParametersDTO {
    private String entity;
    private boolean post;
    private final List<String> positionalArgs = new ArrayList<>();
}