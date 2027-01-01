/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.security

import groovy.transform.CompileStatic
import io.xh.hoist.BaseService
import io.xh.hoist.exception.HttpException
import io.xh.hoist.exception.NotAuthenticatedException
import io.xh.hoist.exception.NotAuthorizedException
import io.xh.hoist.user.HoistUser
import io.xh.hoist.user.IdentityService
import io.xh.hoist.util.Utils

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

import static java.util.Collections.emptyMap
import static org.apache.hc.core5.http.HttpStatus.SC_SERVER_ERROR


/**
 * Abstract base service for processing and confirming user authentications and evaluating incoming
 * requests to determine if authentication is either complete or not required.
 *
 * Apps must define a concrete implementation of this service with the name 'AuthenticationService'.
 */
@CompileStatic
abstract class BaseAuthenticationService extends BaseService {

    IdentityService identityService

    //-----------------------------------
    // Core template methods for override
    //-----------------------------------
    /**
     * Configuration to be made available to the client application before it
     * initiates any authentication or other requests.
     *
     * Override this to provide information on auth methods currently in-use,
     * including any client-side configuration needed to initialize auth.
     *
     * Applications should ensure the data returned by this method is appropriate for
     * public visibility.
     */
    Map getClientConfig() {
        return emptyMap()
    }

    /**
     * Perform authentication on this request.
     *
     * This method is called when a user starts a new session with the server.
     * Implementations should call setUser() to indicate recognition of an authenticated user.
     *
     * Returns boolean, indicating whether the authentication is complete.
     *
     * If true and a user has been set the request will continue with the authorized user.
     * If true and *no* user has been set the framework will throw a 401 Exception.
     *
     * If false returned no further action will be taken on the response.
     * This layer will be assumed to be in the middle of a redirect or protocol based negotiation.
     */
    abstract protected boolean completeAuthentication(HttpServletRequest request, HttpServletResponse response)


    /**
     * Authenticate a request routed to a controller or WebSocket endpoint marked {@link Stateless},
     * from the credentials it carries, such as a token, an API key or a client certificate. Hoist
     * calls this for every such request, and for no other. It ignores any session on the request,
     * creates none, and never calls {@link #completeAuthentication}. Any instance in the cluster can
     * serve the request.
     *
     * As in `completeAuthentication()`, check the credentials and call `setUser()` with the user they
     * identify. For a stateless request, `setUser()` sets the user for this request only. If no user
     * is set, Hoist returns a 401. Unlike `completeAuthentication()`, this method cannot end the
     * request by itself: stateless callers need no redirect.
     *
     * Throw `NotAuthenticatedException` for missing or invalid credentials, or `NotAuthorizedException`
     * for valid credentials that do not permit this request. Any other `HttpException` returns its own
     * status, including one from a failed call to an identity provider. Other exceptions return a 500.
     * Set any headers the refusal needs, such as `WWW-Authenticate`, on the response before throwing.
     *
     * Implementations may set request attributes, such as a token's expiry, for use by controllers.
     *
     * The default implementation throws, so an app must override this to serve `@Stateless` endpoints.
     */
    protected void completeStatelessAuthentication(HttpServletRequest request, HttpServletResponse response) {
        throw new RuntimeException('Stateless authentication not currently implemented by this service.')
    }


    /**
     * Process an interactive username + password based login. App implementations supporting
     * interactive login should return true if the user can be resolved and is authenticated.
     *
     * SSO-based implementations should leave this default implementation in place to indicate that
     * interactive login is not supported.
     */
    boolean login(HttpServletRequest request, String username, String password) {
        return false
    }


    /**
     * Take any app-specific actions to remove cached login information for this user and
     * require an explicit re-login. App implementations supporting interactive logout should return
     * true if logout was either successfully completed or required no further action.
     *
     * Note that this method is called by IdentityService, which will clear the authenticated user
     * from the session provided this method confirms logout from the application perspective.
     *
     * SSO-based implementations should leave this default implementation in place to indicate that
     * interactive logout is not supported.
     */
    boolean logout() {
        return false
    }


    //--------------------
    // Implemented methods
    //--------------------
    /**
     * Called once on every request to ensure request is authenticated before passing through to
     * rest of the framework. Not for override - see completeAuthentication() as main entry
     * point for subclass implementation, and completeStatelessAuthentication() for requests to
     * {@link Stateless} endpoints.
     */
    boolean allowRequest(HttpServletRequest request, HttpServletResponse response) {
        try {
            // 0) Whitelist
            if (isWhitelist(request)) return true

            // 1) Stateless
            if (StatelessRouting.isStateless(request)) {
                completeStatelessAuthentication(request, response)
                if (!identityService.authUser) throw new NotAuthenticatedException()
                return true
            }

            // 2) Standard, session based
            if (identityService.authUser) {
                return true
            }

            if (!completeAuthentication(request, response)) {
                return false
            }

            if (!identityService.authUser) throw new NotAuthenticatedException()

            return true
        } catch (Throwable e) {
            // Do *not* render auth exception to unverified client. Log and return opaque response
            Utils.handleException(exception: e, logTo: this)
            response.setStatus((e instanceof HttpException ? e.statusCode : null) ?: SC_SERVER_ERROR)
            response.flushBuffer()
            return false
        }
    }

    /**
     * Set the authenticated user, to be called by implementations of completeAuthentication()
     * when an active user has been reliably determined.
     *
     * Will throw an exception if the user presented is inactive.
     */
    protected void setUser(HttpServletRequest request, HoistUser user) {
        if (!user.active) {
            throw new NotAuthorizedException("'${user.username}' is not an active user.")
        }
        identityService.noteUserAuthenticated(request, user)
    }

    /**
     * Identify requests that do not require an authenticated user. App AuthenticationServices can
     * whitelist additional requests, but should call this superclass implementation to ensure
     * required auth URIs are included.
     */
    protected boolean isWhitelist(HttpServletRequest request) {
        def path = request.requestURI - request.contextPath
        return whitelistURIs.contains(path)
    }

    /**
     * Full paths, below the context path, that should not require authentication. A request must
     * match an entry exactly. These are Hoist endpoints called in the process of auth, or from
     * which we wish to always return data.
     *
     * Note that this deliberately does *not* contain the authStatus check URI. We do not whitelist
     * that URI as otherwise SSO-based apps will not have a first shot at installing a user on the
     * session within their completeAuthentication() implementations.
     *
     * Implementations can mutate to add custom entries but should take care to leave these in place.
     */
    protected List<String> whitelistURIs = [
        '/ping',  // legacy alias for /xh/ping (via UrlMappings)
        '/xh/login',
        '/xh/logout',
        '/xh/ping',
        '/xh/version',
        '/xh/authConfig'
    ]

    @Override
    Map getAdminStats() { [whitelistURIs: whitelistURIs] }

    @Override
    List<String> getComparableAdminStats() { ['whitelistURIs'] }
}
