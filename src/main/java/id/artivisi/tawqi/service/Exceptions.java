package id.artivisi.tawqi.service;

/** Service-level failures, mapped to RFC 7807 responses by the API layer. */
public final class Exceptions {

    private Exceptions() {
    }

    /** 400: a request field is missing or invalid. */
    public static class InvalidRequestException extends RuntimeException {
        private final String field;

        public InvalidRequestException(String field, String message) {
            super(field + ": " + message);
            this.field = field;
        }

        public String field() {
            return field;
        }
    }

    /** 403: the caller is not permitted to do this (API key scope, signer allow-list). */
    public static class NotPermittedException extends RuntimeException {
        public NotPermittedException(String message) {
            super(message);
        }
    }

    /** 404 */
    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String message) {
            super(message);
        }
    }

    /** 409: conflicts with existing state (externalReference reuse, wrong status). */
    public static class ConflictException extends RuntimeException {
        public ConflictException(String message) {
            super(message);
        }
    }
}
