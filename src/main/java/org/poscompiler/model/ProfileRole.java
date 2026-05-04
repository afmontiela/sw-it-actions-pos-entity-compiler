package org.poscompiler.model;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.constants.Constants;

import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
public class ProfileRole {
    private String perfilIDM;
    private String applicationTemplateId;
    private String perfilUserTemplate;

    public ProfileRole() {
        perfilIDM = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        applicationTemplateId = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
        perfilUserTemplate = Constants.PLACE_HOLDER_ENACTOR_OUTPUT;
    }
}
