package org.poscompiler.core.exception;

/**
 * Thrown when a CSV file does not comply with the expected format,
 * is corrupted, or fails structural validations during processing.
 */
public class InvalidCsvFileException extends RuntimeException {

    /**
     * Constructs a new exception with the specified detail message.
     *
     * @param message the detail message explaining the reason for the failure.
     */
    public InvalidCsvFileException(String message) {
        super(message);
    }

    /**
     * Constructs a new exception with the specified detail message and
     * the root cause of the error.
     *
     * @param message the detail message explaining the reason for the failure.
     * @param cause the underlying cause that triggered this exception.
     */
    public InvalidCsvFileException(String message, Throwable cause) {
        super(message, cause);
    }
}