package org.poscompiler.user.service.impl;

import org.poscompiler.user.service.UserIdGenerator;

import java.util.Random;

public class RandomUserIdGenerator implements UserIdGenerator {

    private final Random random;

    public RandomUserIdGenerator() {
        this.random = new Random();
    }

    @Override
    public String generate() {
        return String.valueOf(random.nextInt(1_000_000, 9_999_999));
    }
}
