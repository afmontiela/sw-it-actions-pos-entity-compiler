package org.poscompiler.service;

import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.model.UserXML;

import java.util.List;

public interface UserMapper {
    List<UserXML> map(List<LayoutPOS> records);
}
