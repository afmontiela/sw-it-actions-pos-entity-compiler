package org.poscompiler.user.service;

import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.user.binding.UserXML;

import java.util.List;

/**
 * Strategy interface for mapping raw user DTOs to JAXB user XML objects.
 * <p>Implementations define the conversion logic from CSV layout records to XML binding objects.</p>
 */
public interface UserMapper {

    /**
     * Maps a list of raw user DTOs to a list of JAXB user XML objects.
     *
     * @param records the list of {@link LayoutUserDTO} records to map
     * @return the list of mapped {@link UserXML} objects
     */
    List<UserXML> map(List<LayoutUserDTO> records);
}
