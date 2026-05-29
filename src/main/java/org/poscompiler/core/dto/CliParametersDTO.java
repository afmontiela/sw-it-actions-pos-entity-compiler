package org.poscompiler.core.dto;

import lombok.*;

import java.util.ArrayList;
import java.util.List;

/**
 * DTO that encapsulates the parsed command-line arguments.
 * <p>
 * Contains the selected entity ({@code user|store|etc}), the HTTP post flag,
 * and the list of positional arguments (input path, XSD path, output dir).
 * </p>
 */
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