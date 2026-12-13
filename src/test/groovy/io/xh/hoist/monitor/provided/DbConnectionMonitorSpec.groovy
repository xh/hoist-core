/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.monitor.provided

import io.xh.hoist.admin.ConnectionPoolMonitoringService
import io.xh.hoist.monitor.Monitor
import io.xh.hoist.monitor.MonitorResult
import spock.lang.Specification

import java.lang.reflect.Field
import java.sql.SQLException

import static io.xh.hoist.util.DateTimeUtils.MINUTES
import static java.lang.System.currentTimeMillis

/** Covers the new connection step of `xhDbConnectionMonitor`, incl. its hold after a rejected login. */
class DbConnectionMonitorSpec extends Specification {

    static class StubPoolService extends ConnectionPoolMonitoringService {
        boolean canTest = true
        int newConnections = 0
        Closure onNewConnection = {}

        void testPooledConnection(String tableName) {}
        boolean canTestNewConnection() { canTest }
        void testNewConnection() {
            newConnections++
            onNewConnection()
        }
    }

    static class TestMonitorDefinitionService extends DefaultMonitorDefinitionService {
        StubPoolService pool = new StubPoolService()
        def getConnectionPoolMonitoringService() { pool }
    }

    private static final Field FAILURE_FIELD =
        DefaultMonitorDefinitionService.getDeclaredField('lastNewDbConnectionFailure').tap { accessible = true }

    private static Map getLastFailure(DefaultMonitorDefinitionService svc) { FAILURE_FIELD.get(svc) as Map }

    private static MonitorResult run(DefaultMonitorDefinitionService svc, String params = null) {
        def ret = new MonitorResult(monitor: new Monitor(code: 'xhDbConnectionMonitor', params: params))
        svc.xhDbConnectionMonitor(ret)
        ret
    }

    private static Closure rejectLogin(String message = 'Access denied for user') {
        return { throw new SQLException(message) }
    }

    def 'tests a new connection after the pooled query'() {
        given:
        def svc = new TestMonitorDefinitionService()

        when:
        def result = run(svc)

        then:
        svc.pool.newConnections == 1
        result.metric != null
        !result.message
    }

    def 'skips the new connection when testNewConnection is false'() {
        given:
        def svc = new TestMonitorDefinitionService()

        when:
        run(svc, '{"testNewConnection": false}')

        then:
        svc.pool.newConnections == 0
    }

    def 'skips with a message when the pool cannot test a new connection'() {
        given:
        def svc = new TestMonitorDefinitionService()
        svc.pool.canTest = false

        when:
        def result = run(svc)

        then:
        svc.pool.newConnections == 0
        result.message.startsWith('New connection test skipped')
    }

    def 'does not retry a rejected login until testNewConnectionRetryMins has passed, then retries'() {
        given:
        def svc = new TestMonitorDefinitionService()
        svc.pool.onNewConnection = rejectLogin()

        when:
        run(svc, params)

        then:
        thrown(SQLException)

        when: 'the next run reports the failure without a new login'
        svc.pool.onNewConnection = {}
        run(svc, params)

        then:
        def ex = thrown(RuntimeException)
        ex.message == "New connection failed - not retried for $retryMins minutes: Access denied for user"
        svc.pool.newConnections == 1

        when: 'the wait has passed'
        getLastFailure(svc).time = currentTimeMillis() - (retryMins + 1) * MINUTES
        run(svc, params)

        then:
        svc.pool.newConnections == 2
        getLastFailure(svc) == null

        where:
        params                                | retryMins
        null                                  | 60
        '{"testNewConnectionRetryMins": 5}'   | 5
    }

    def 'does not hold off retries after a failure that is not a rejected login'() {
        given:
        def svc = new TestMonitorDefinitionService()
        svc.pool.onNewConnection = { throw new RuntimeException('Driver did not accept URL') }

        when:
        run(svc)

        then:
        thrown(RuntimeException)
        getLastFailure(svc) == null
    }

    def 'records a rejected login with no message as a failure'() {
        given:
        def svc = new TestMonitorDefinitionService()
        svc.pool.onNewConnection = { throw new SQLException() }

        when:
        run(svc)

        then:
        thrown(SQLException)
        getLastFailure(svc).message == 'SQLException'
    }

    def 'clearCaches allows an immediate retry after a rejected login'() {
        given:
        def svc = new TestMonitorDefinitionService()
        svc.pool.onNewConnection = rejectLogin()

        when:
        run(svc)

        then:
        thrown(SQLException)

        when:
        svc.pool.onNewConnection = {}
        svc.clearCaches()
        run(svc)

        then:
        svc.pool.newConnections == 2
        getLastFailure(svc) == null
    }
}
