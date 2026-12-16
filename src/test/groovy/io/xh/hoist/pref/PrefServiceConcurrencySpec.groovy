/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.pref

import grails.testing.services.ServiceUnitTest
import io.xh.hoist.ConcurrentWriteSupport.RetryLog
import io.xh.hoist.test.HoistUnitTest
import org.grails.orm.hibernate.HibernateDatastore
import org.hibernate.FlushMode
import org.hibernate.Session
import org.springframework.transaction.support.TransactionTemplate
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

import static io.xh.hoist.ConcurrentWriteSupport.createH2Datastore
import static io.xh.hoist.ConcurrentWriteSupport.createOtherTransactionTemplate
import static io.xh.hoist.ConcurrentWriteSupport.recordRetries
import static io.xh.hoist.ConcurrentWriteSupport.runConcurrently

/**
 * Tests that concurrent writes of a preference for one user all succeed, as when several browser
 * tabs start at once. Runs against Hibernate on H2, so the unique index on `xh_user_preference`
 * and the version check on its rows are real.
 */
class PrefServiceConcurrencySpec extends Specification implements ServiceUnitTest<PrefService>, HoistUnitTest {

    static final int WRITERS = 8
    static final int ROUNDS = 20

    @Shared @AutoCleanup HibernateDatastore datastore
    @Shared @AutoCleanup('shutdownNow') ExecutorService pool = Executors.newFixedThreadPool(WRITERS)
    @Shared TransactionTemplate otherTransaction = createOtherTransactionTemplate('prefOtherDb')

    RetryLog retries

    def setupSpec() {
        datastore = createH2Datastore('prefConcurrency', Preference, UserPreference)
        Preference.withNewTransaction {
            new Preference(name: 'theme', type: 'string', defaultValue: 'light').save(flush: true)
            new Preference(name: 'size', type: 'int', defaultValue: '1').save(flush: true)
        }
    }

    def setup() {
        // Create the service here. Grails creates it lazily on first access, which is not thread safe.
        assert service
        retries = recordRetries()
    }

    def cleanup() {
        retries.stop()
    }

    def 'concurrent first writes of a pref for one user all succeed - #mode'() {
        when: 'several writers set the same unset pref at once, for a fresh user each round'
        List<Throwable> failures = []
        ROUNDS.times { round ->
            failures.addAll(runConcurrently(pool, WRITERS) { int i ->
                inContext(mode) {
                    service.setString('theme', "value$i", "$mode-$round")
                    // The session bound to the thread is still usable after a lost race.
                    assert service.getString('theme', "$mode-$round") ==~ /value\d/
                }
            })
        }
        println "PrefServiceConcurrencySpec[$mode]: retries=${retries.retryCount}, " +
            "attempts of retried writes=${retries.attemptsOfRetriedWrites.countBy { it }.sort()}"

        then: 'none fail, and each user has a single row holding one of the written values'
        failures.isEmpty()
        retries.exhaustedCount == 0
        (0..<ROUNDS).every { round ->
            def rows = UserPreference.withNewSession { UserPreference.findAllByUsername("$mode-$round") }
            rows.size() == 1 && rows[0].userValue ==~ /value\d/
        }

        where:
        mode << ['bare', 'osiv', 'osiv-other-tx']
    }

    def 'a write is committed when another transaction manager has a transaction open - #mode'() {
        when:
        inContext(mode) { service.setString('theme', 'dark', "single-$mode") }

        then:
        UserPreference.withNewSession { UserPreference.findAllByUsername("single-$mode") }*.userValue == ['dark']

        where:
        mode << ['other-tx', 'osiv-other-tx']
    }

    def 'a write within a caller transaction joins it'() {
        when:
        Preference.withNewTransaction { status ->
            service.setString('theme', 'dark', 'joiner')
            status.setRollbackOnly()
        }

        then: 'the write rolled back with the caller'
        UserPreference.withNewSession { UserPreference.findAllByUsername('joiner') }.isEmpty()
    }

    def 'an invalid value fails validation on its single attempt'() {
        when:
        service.setPreference('size', 'notAnInt', 'invalid')

        then:
        thrown(grails.validation.ValidationException)
        retries.retryCount == 0
    }

    //------------------------
    // Implementation
    //------------------------
    /**
     * Run the closure in one of these contexts:
     *  - `bare` - nothing bound to the thread, as for a background thread.
     *  - `osiv` - a session bound with flush mode MANUAL but no transaction, as Grails' Open
     *    Session In View interceptor binds for a request.
     *  - `other-tx` - a transaction open on a transaction manager for another datasource.
     */
    private Object inContext(String mode, Closure fn) {
        switch (mode) {
            case 'bare': return fn.call()
            case 'osiv': return osiv(fn)
            case 'other-tx': return otherTransaction.execute { fn.call() }
            case 'osiv-other-tx': return osiv { otherTransaction.execute { fn.call() } }
        }
        throw new IllegalArgumentException(mode)
    }

    private Object osiv(Closure fn) {
        UserPreference.withNewSession { Session session ->
            session.hibernateFlushMode = FlushMode.MANUAL
            fn.call()
        }
    }
}
