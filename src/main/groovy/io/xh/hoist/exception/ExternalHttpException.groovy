package io.xh.hoist.exception

/**
 * Exception indicating an HTTP call to an external server failed.
 */
class ExternalHttpException extends HttpException {

    ExternalHttpException(String msg, Throwable cause, Integer statusCode = null) {
        super(msg, cause, statusCode)
    }
}
