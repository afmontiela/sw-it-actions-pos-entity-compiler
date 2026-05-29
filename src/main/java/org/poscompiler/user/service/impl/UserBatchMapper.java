package org.poscompiler.user.service.impl;

import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.user.binding.UserXML;
import org.poscompiler.core.service.BatchMapper;
import org.poscompiler.user.service.UserMapper;

import java.util.List;

/**
 * {@link BatchMapper} implementation that converts a list of {@link LayoutUserDTO} records
 * into a single {@link UserBatch} XML root object by delegating to a {@link UserMapper}.
 */
public class UserBatchMapper implements BatchMapper<LayoutUserDTO, UserBatch> {

    private final UserMapper userMapper;

    public UserBatchMapper(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public UserBatch mapToBatch(List<LayoutUserDTO> records) {
        List<UserXML> users = userMapper.map(records);

        UserBatch batch = new UserBatch();
        batch.setUsers(users);

        return batch;
    }
}