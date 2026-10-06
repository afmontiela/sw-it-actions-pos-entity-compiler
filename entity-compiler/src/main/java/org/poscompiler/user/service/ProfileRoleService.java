package org.poscompiler.user.service;

import org.poscompiler.user.binding.ProfileRole;

/**
 * Service interface for resolving profile roles by application template ID.
 * <p>Provides a mapping from template identifiers to their corresponding POS profile roles.</p>
 */
public interface ProfileRoleService {

    /**
     * Retrieves the profile role associated with the given application template ID.
     *
     * @param applicationTemplateId the application template identifier to look up
     * @return the matching {@link ProfileRole}, or {@code null} if not found
     */
    ProfileRole getProfileRole(String applicationTemplateId);
}
