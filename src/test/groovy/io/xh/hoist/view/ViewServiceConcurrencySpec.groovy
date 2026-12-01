/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.view

import grails.testing.services.ServiceUnitTest
import io.xh.hoist.ConcurrentWriteSupport.RetryLog
import io.xh.hoist.jsonblob.JsonBlob
import io.xh.hoist.jsonblob.JsonBlobConfig
import io.xh.hoist.jsonblob.JsonBlobService
import io.xh.hoist.test.HoistUnitTest
import io.xh.hoist.util.GormUtils
import org.grails.orm.hibernate.HibernateDatastore
import org.hibernate.FlushMode
import org.hibernate.Session
import org.springframework.transaction.support.TransactionTemplate
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.sql.Connection
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

import static io.xh.hoist.ConcurrentWriteSupport.createH2Datastore
import static io.xh.hoist.ConcurrentWriteSupport.createOtherTransactionTemplate
import static io.xh.hoist.ConcurrentWriteSupport.recordRetries
import static io.xh.hoist.ConcurrentWriteSupport.runConcurrently
import static io.xh.hoist.json.JSONParser.parseObject
import static io.xh.hoist.view.ViewService.STATE_BLOB_NAME

/**
 * Tests that concurrent updates to a user's view state all succeed and all apply, as when several
 * browser tabs start at once. Runs against Hibernate on H2 with the schema GORM builds, so the
 * unique index on the blob token and the version check on its rows are real.
 */
class ViewServiceConcurrencySpec extends Specification implements ServiceUnitTest<ViewService>, HoistUnitTest {

    static final String TYPE = 'portfolioGrid'
    static final int WRITERS = 8
    static final int ROUNDS = 20

    @Shared @AutoCleanup HibernateDatastore datastore
    @Shared @AutoCleanup('shutdownNow') ExecutorService pool = Executors.newFixedThreadPool(WRITERS)
    @Shared TransactionTemplate otherTransaction = createOtherTransactionTemplate('viewOtherDb')

    JsonBlobService blobService
    RetryLog retries

    def setupSpec() {
        datastore = createH2Datastore('viewConcurrency', JsonBlob)
    }

    def setup() {
        testConfigService.registerTypedConfig('xhJsonBlobConfig', JsonBlobConfig)
        blobService = defineService(JsonBlobService)
        // Create the service here. Grails creates it lazily on first access, which is not thread safe.
        assert service
        retries = recordRetries()
    }

    def cleanup() {
        retries.stop()
    }

    def 'the schema GORM builds has a unique index on the blob token'() {
        expect:
        uniqueIndexColumns().contains(['TOKEN'])
        !uniqueIndexColumns().any { it.contains('NAME') }
    }

    def 'concurrent first updates of view state for one user all succeed and apply - #mode'() {
        when: 'several writers each set the current view of their own view instance at once'
        List<Throwable> failures = []
        ROUNDS.times { round ->
            failures.addAll(runConcurrently(pool, WRITERS) { int i ->
                inContext(mode) {
                    service.updateState(TYPE, "instance$i", [currentView: "view$i"], "$mode-$round")
                    // The session bound to the thread is still usable after a lost race.
                    assert service.getAllData(TYPE, "instance$i", "$mode-$round").state.currentView == "view$i"
                }
            })
        }
        println "ViewServiceConcurrencySpec[$mode]: retries=${retries.retryCount}, " +
            "attempts of retried writes=${retries.attemptsOfRetriedWrites.countBy { it }.sort()}"

        then: 'none fail, and each user has a single state blob holding every update'
        failures.isEmpty()
        retries.exhaustedCount == 0
        (0..<ROUNDS).every { round -> stateBlobs("$mode-$round").size() == 1 }
        (0..<ROUNDS).every { round -> currentViews("$mode-$round") == allViews() }

        where:
        mode << ['bare', 'osiv', 'osiv-other-tx']
    }

    def 'concurrent first updates still apply when an archived state blob holds the token'() {
        given: 'each user has an archived state blob, created with the token a new one would take'
        List<String> archivedTokens = (0..<ROUNDS).collect { round ->
            service.updateState(TYPE, 'old', [currentView: 'old'], "archived-$round")
            def token = stateBlobs("archived-$round")[0].token
            blobService.archive(token, "archived-$round")
            token
        }

        when:
        List<Throwable> failures = []
        ROUNDS.times { round ->
            failures.addAll(runConcurrently(pool, WRITERS) { int i ->
                service.updateState(TYPE, "instance$i", [currentView: "view$i"], "archived-$round")
            })
        }

        then: 'the new blob took the token, and the archived one was given another'
        failures.isEmpty()
        (0..<ROUNDS).every { round ->
            def active = stateBlobs("archived-$round").findAll { !it.archivedDate }
            active.size() == 1 && active[0].token == archivedTokens[round] && currentViews("archived-$round") == allViews()
        }
        (0..<ROUNDS).every { round ->
            def archived = stateBlobs("archived-$round").findAll { it.archivedDate }
            archived.size() == 1 && archived[0].token.size() == 8
        }
    }

    def 'concurrent createOrUpdate calls for one blob leave a single blob'() {
        when: 'createOrUpdate does not retry, so the losers fail'
        List<Throwable> failures = []
        ROUNDS.times { round ->
            failures.addAll(runConcurrently(pool, WRITERS) { int i ->
                blobService.createOrUpdate(TYPE, 'shared', [value: [writer: i]], "upsert-$round")
            })
        }

        then: 'every failure is a write conflict, and no duplicate was created'
        failures.every { GormUtils.isWriteConflict(it) }
        (0..<ROUNDS).every { round ->
            JsonBlob.withNewSession { JsonBlob.findAllByTypeAndNameAndOwner(TYPE, 'shared', "upsert-$round") }.size() == 1
        }
    }

    def 'concurrent pinned view creates for a new user never leave duplicate state'() {
        when: 'create joins its own transaction to the state update, so a lost race is not retried'
        List<Throwable> failures = []
        ROUNDS.times { round ->
            failures.addAll(runConcurrently(pool, WRITERS) { int i ->
                service.create([type: TYPE, name: "view$i", isPinned: true, value: [:]], "pinner-$round")
            })
        }
        def views = JsonBlob.withNewSession { JsonBlob.findAllByTypeAndOwnerLikeAndNameNotEqual(TYPE, 'pinner-%', STATE_BLOB_NAME) }
        println "ViewServiceConcurrencySpec[pinned create]: failed creates=${failures.size()} of ${ROUNDS * WRITERS}"

        then: 'a create that loses the race fails as a conflict and is rolled back with its view'
        failures.every { GormUtils.isWriteConflict(it) }
        views.size() == ROUNDS * WRITERS - failures.size()
        (0..<ROUNDS).every { round -> stateBlobs("pinner-$round").size() == 1 }
    }

    def 'existing duplicate state blobs fail an update once, without retries'() {
        given: 'two active state blobs for one user, as the old race could leave behind'
        JsonBlob.withNewTransaction {
            2.times {
                new JsonBlob(type: TYPE, name: STATE_BLOB_NAME, owner: 'dupes', value: '{}').save(validate: false, flush: true)
            }
        }

        when:
        service.updateState(TYPE, 'default', [autoSave: true], 'dupes')

        then:
        thrown(grails.validation.ValidationException)
        retries.retryCount == 0
    }

    def 'a state update within a caller transaction joins it'() {
        when:
        JsonBlob.withNewTransaction { status ->
            service.updateState(TYPE, 'default', [autoSave: true], 'joiner')
            status.setRollbackOnly()
        }

        then: 'the update rolled back with the caller'
        stateBlobs('joiner').isEmpty()
    }

    def 'state is created if missing and then updated in place'() {
        when:
        service.updateState(TYPE, 'default', [autoSave: true], 'single')
        def state = service.updateState(TYPE, 'default', [currentView: 'abc'], 'single')

        then:
        state == [userPinned: [:], autoSave: true, currentView: 'abc']
        stateBlobs('single').size() == 1
        stateBlobs('single')[0].token.size() == 16
    }

    //------------------------
    // Implementation
    //------------------------
    private List<JsonBlob> stateBlobs(String owner) {
        JsonBlob.withNewSession { JsonBlob.findAllByTypeAndNameAndOwner(TYPE, STATE_BLOB_NAME, owner) }
    }

    private Map currentViews(String owner) {
        def blob = stateBlobs(owner).find { !it.archivedDate }
        parseObject(blob.value).currentView as Map
    }

    private Map allViews() {
        (0..<WRITERS).collectEntries { ["instance$it".toString(), "view$it".toString()] }
    }

    /** Columns of each unique index on `xh_json_blob`, as H2 reports them. */
    private List<List<String>> uniqueIndexColumns() {
        JsonBlob.withNewSession { Session session ->
            session.doReturningWork { Connection conn ->
                def rs = conn.metaData.getIndexInfo(null, null, 'XH_JSON_BLOB', true, false),
                    ret = [:].withDefault { [] }
                while (rs.next()) ret[rs.getString('INDEX_NAME')] << rs.getString('COLUMN_NAME')
                ret.values() as List
            }
        } as List<List<String>>
    }

    /**
     * Run the closure in one of these contexts:
     *  - `bare` - nothing bound to the thread, as for a background thread.
     *  - `osiv` - a session bound with flush mode MANUAL but no transaction, as Grails' Open
     *    Session In View interceptor binds for a request.
     *  - `osiv-other-tx` - as `osiv`, with a transaction open on a transaction manager for another
     *    datasource.
     */
    private Object inContext(String mode, Closure fn) {
        switch (mode) {
            case 'bare': return fn.call()
            case 'osiv': return osiv(fn)
            case 'osiv-other-tx': return osiv { otherTransaction.execute { fn.call() } }
        }
        throw new IllegalArgumentException(mode)
    }

    private Object osiv(Closure fn) {
        JsonBlob.withNewSession { Session session ->
            session.hibernateFlushMode = FlushMode.MANUAL
            fn.call()
        }
    }
}
