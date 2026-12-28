package com.opendatajungle.knowledge.api.business.exception;

public class ReferenceDataUnavailableException extends RuntimeException {

    public ReferenceDataUnavailableException(Throwable cause) {
        super("The reference-data service could not be reached", cause);
    }
}
