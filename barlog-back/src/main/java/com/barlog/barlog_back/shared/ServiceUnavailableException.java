package com.barlog.barlog_back.shared;

/** Thrown when an external dependency (e.g. video storage) is unreachable or misconfigured (maps to 503). */
public class ServiceUnavailableException extends RuntimeException {
    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
