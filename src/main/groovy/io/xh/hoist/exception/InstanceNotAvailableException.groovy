package io.xh.hoist.exception

/**
 * Exception for use when the server instance is not yet ready for requests.
 */
class InstanceNotAvailableException extends RoutineRuntimeException {
    InstanceNotAvailableException(String s) {
        super(s)
    }
}
