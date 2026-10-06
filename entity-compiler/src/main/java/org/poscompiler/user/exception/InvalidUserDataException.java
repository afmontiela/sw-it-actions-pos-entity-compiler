package org.poscompiler.user.exception;

/**
 * Thrown when the provided user data or user entity fails to meet
 * business rules or system validation constraints.
 */
public class InvalidUserDataException extends RuntimeException {

    /**
     * Constructs a new exception with the specified detail message.
     *
     * @param message the detail message describing which user data was invalid.
     */
    public InvalidUserDataException(String message) {
        super(message);
    }
}