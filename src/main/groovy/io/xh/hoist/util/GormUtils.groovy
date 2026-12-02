/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.util

import groovy.transform.CompileStatic
import io.xh.hoist.log.LogSupport
import io.xh.hoist.log.SimpleLogger
import org.grails.datastore.gorm.GormEnhancer
import org.grails.datastore.gorm.GormStaticApi
import org.hibernate.StaleStateException
import org.hibernate.exception.LockAcquisitionException
import org.springframework.dao.ConcurrencyFailureException
import org.springframework.dao.DuplicateKeyException
import org.springframework.transaction.TransactionStatus
import org.springframework.validation.BindingResult
import org.springframework.validation.Errors

import java.sql.SQLException
import java.util.concurrent.ThreadLocalRandom

/**
 * Hoist utilities for working with GORM domain objects.
 */
@CompileStatic
class GormUtils {

    /** Maximum attempts made by {@link #withWriteConflictRetry}. */
    static final int MAX_WRITE_ATTEMPTS = 10

    private static final LogSupport log = new SimpleLogger(GormUtils.name)

    /**
     * Run a read-then-write of domain objects in a transaction, retrying it if it conflicts with
     * a concurrent write of the same rows - e.g. two requests that both find no row for a unique
     * key and both insert one, or that both update the same version of a row. The database is the
     * arbiter, so this works across a cluster.
     *
     * The closure must do all of its reads within itself, so that a retry re-reads the rows the
     * other writer committed. Reads should pass `cache: false`, so a retry is not served a stale
     * result from the query cache.
     *
     * Each attempt runs in a transaction on the domain class's datastore, with REQUIRED
     * propagation:
     *
     *  - If the datastore already has a transaction, the closure joins it and is not retried. A
     *    failure marks that transaction for rollback, so the caller decides the outcome.
     *  - Otherwise the first attempt starts a transaction on the session bound to the thread, if
     *    any (e.g. Open Session In View), just as a `@Transactional` method does. On success this
     *    behaves exactly like one - its commit also flushes any other changes pending in that
     *    session.
     *  - If that attempt loses a race, Spring rolls it back and clears the bound session, as for
     *    any failed `@Transactional` method. Entities the caller loaded into that session earlier
     *    become detached, and touching their lazy associations then throws. Each retry runs in a
     *    new session that is closed afterwards, so the closure's result is detached.
     *
     * @param domainClass domain class whose datastore runs the transaction.
     * @param fn closure to run.
     * @return the closure's result.
     */
    static <T> T withWriteConflictRetry(Class domainClass, Closure<T> fn) {
        GormStaticApi api = GormEnhancer.findStaticApi(domainClass)
        String entity = domainClass.simpleName
        for (int attempt = 1; ; attempt++) {
            boolean ownsTransaction = attempt > 1
            Closure<T> inTransaction = { TransactionStatus status ->
                if (status.newTransaction) ownsTransaction = true
                fn.call()
            }
            try {
                T ret = attempt == 1 ?
                    (T) api.withTransaction(inTransaction) :
                    (T) api.withNewSession { api.withTransaction(inTransaction) }
                if (attempt > 1) log.logDebug('Write succeeded after conflict', [entity: entity, attempts: attempt])
                return ret
            } catch (Exception e) {
                if (!ownsTransaction || !isWriteConflict(e)) throw e
                if (attempt >= MAX_WRITE_ATTEMPTS) {
                    log.logWarn('Write failed - conflicts persisted', [entity: entity, attempts: attempt], e.message)
                    throw e
                }
                log.logDebug('Retrying write after conflict', [entity: entity, attempt: attempt], e.class.simpleName)
                // Brief random pause, so that writers contending for one row spread out.
                Thread.sleep(ThreadLocalRandom.current().nextLong(1, 10L * attempt))
            }
        }
    }

    /**
     * True if the exception, or one of its causes, shows that a write lost a race with a
     * concurrent write, so that running it again against fresh data can succeed:
     *
     *  - a unique key violation from the database,
     *  - a failed GORM `unique` check on an object being inserted,
     *  - a failed version check, a lock timeout or a deadlock.
     *
     * Other integrity violations (not-null, foreign key, check) are not conflicts. Nor is a failed
     * `unique` check on an object that already exists - that means duplicate rows exist, and a
     * retry would fail the same way.
     */
    static boolean isWriteConflict(Throwable t) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>())
        for (Throwable e = t; e != null && seen.size() < 20 && seen.add(e); e = e.cause) {
            // Check validation errors first - GORM's own ValidationException extends
            // DataIntegrityViolationException, but only some validation failures are conflicts.
            if (e instanceof grails.validation.ValidationException) {
                return isInsertUniqueFailure(e.errors)
            }
            if (e instanceof org.grails.datastore.mapping.validation.ValidationException) {
                return isInsertUniqueFailure(e.errors)
            }
            if (e instanceof DuplicateKeyException ||
                e instanceof ConcurrencyFailureException ||
                e instanceof StaleStateException ||
                e instanceof LockAcquisitionException
            ) return true
            if (e instanceof SQLException && isUniqueViolation(e)) return true
        }
        return false
    }

    //------------------------
    // Implementation
    //------------------------
    // SQLState 23505 is a unique violation in H2, Postgres, DB2 and Derby. Others report the
    // generic 23000 with a vendor code: MySQL 1062, SQL Server and Sybase 2601 / 2627, Oracle 1.
    private static boolean isUniqueViolation(SQLException e) {
        e.SQLState == '23505' || (e.SQLState == '23000' && e.errorCode in [1062, 2601, 2627, 1])
    }

    // GORM's `unique` constraint rejects with code 'unique'. A custom validator can signal the same
    // with GORM's default not-unique message code, as `JsonBlob` does.
    private static boolean isInsertUniqueFailure(Errors errors) {
        def isUnique = errors?.allErrors?.any { err ->
            err.codes?.any { it == 'unique' || it == 'default.not.unique.message' }
        }
        return isUnique && errors instanceof BindingResult && isUnsaved(((BindingResult) errors).target)
    }

    private static boolean isUnsaved(Object target) {
        try {
            return target != null && ((GroovyObject) target).getProperty('id') == null
        } catch (Exception ignored) {
            return false
        }
    }
}
