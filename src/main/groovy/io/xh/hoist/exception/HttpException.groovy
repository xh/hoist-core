package io.xh.hoist.exception

/**
 * An Exception associated with an HTTP error code.
 */
class HttpException extends RuntimeException {

    Integer statusCode

    HttpException(String msg, Throwable cause, Integer statusCode) {
        super(msg, cause)
        this.statusCode = statusCode
    }
}
