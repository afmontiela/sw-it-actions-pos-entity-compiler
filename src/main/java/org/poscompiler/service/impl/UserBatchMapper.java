package org.poscompiler.service.impl;

import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.model.UserBatch;
import org.poscompiler.model.UserXML;
import org.poscompiler.service.BatchMapper;
import org.poscompiler.service.UserMapper;

import java.util.List;

public class UserBatchMapper implements BatchMapper<LayoutPOS, UserBatch> {

    private final UserMapper userMapper;

    public UserBatchMapper(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public UserBatch mapToBatch(List<LayoutPOS> records) {
        List<UserXML> users = userMapper.map(records);

        UserBatch batch = new UserBatch();
        batch.setUsers(users);

        return batch;
    }
}