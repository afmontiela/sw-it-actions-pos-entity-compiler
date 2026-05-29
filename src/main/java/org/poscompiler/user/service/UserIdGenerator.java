package org.poscompiler.user.service;

/**
 * Strategy interface for generating unique user identifiers.
 * <p>Implementations provide different strategies for creating user IDs
 * (e.g., random, sequential, UUID-based).</p>
 */
public interface UserIdGenerator {

    /**
     * Generates a unique user identifier string.
     *
     * @return a generated user ID
     */
    String generate();
}
