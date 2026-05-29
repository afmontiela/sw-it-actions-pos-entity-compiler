package org.poscompiler.user.binding;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import org.poscompiler.core.Constants;

/**
 * Model representing a profile role mapping for POS users.
 * <p>Associates an application template ID with a user profile template and an IDM identifier.</p>
 */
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
