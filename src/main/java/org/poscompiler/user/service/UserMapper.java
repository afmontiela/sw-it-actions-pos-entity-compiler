package org.poscompiler.user.service;

import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.user.binding.UserXML;

import java.util.List;

public interface UserMapper {
    List<UserXML> map(List<LayoutUserDTO> records);
}
