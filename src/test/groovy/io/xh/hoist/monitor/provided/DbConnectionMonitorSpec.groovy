/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.monitor.provided

import io.xh.hoist.monitor.Monitor
import io.xh.hoist.monitor.MonitorResult
import org.apache.tomcat.jdbc.pool.DataSource as PooledDataSource
import spock.lang.Specification

import javax.sql.DataSource
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.sql.DriverPropertyInfo
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Logger

import static io.xh.hoist.util.DateTimeUtils.MINUTES
import static java.lang.System.currentTimeMillis

/** Covers the new connection step of `xhDbConnectionMonitor`. */
class DbConnectionMonitorSpec extends Specification {

    static class TestMonitorDefinitionService extends DefaultMonitorDefinitionService {
        DataSource testDataSource
        def getDataSource() { testDataSource }
    }

    /** Records each connect call. Tomcat loads this class by name, as it does a real driver. */
    static class RecordingDriver implements Driver {
        static String lastUrl
        static Properties lastProps
        static boolean closed
        static Closure<Connection> onConnect

        static void reset() {
            lastUrl = null
            lastProps = null
            closed = false
            onConnect = { [close: { closed = true }] as Connection }
        }

        Connection connect(String url, Properties info) {
            lastUrl = url
            lastProps = info
            onConnect()
        }

        boolean acceptsURL(String url) { true }
        DriverPropertyInfo[] getPropertyInfo(String url, Properties info) { [] as DriverPropertyInfo[] }
        int getMajorVersion() { 1 }
        int getMinorVersion() { 0 }
        boolean jdbcCompliant() { false }
        Logger getParentLogger() { throw new SQLFeatureNotSupportedException() }
    }

    def setup() {
        RecordingDriver.reset()
    }

    private static PooledDataSource driverPool() {
        def ret = new PooledDataSource()
        ret.url = 'jdbc:test:db'
        ret.driverClassName = RecordingDriver.name
        ret.username = 'appUser'
        ret.password = 'secret'
        ret.dbProperties = [connectTimeout: '15000'] as Properties
        ret
    }

    private static AtomicLong pendingSince(DefaultMonitorDefinitionService svc) {
        def field = DefaultMonitorDefinitionService.getDeclaredField('newDbConnectionPendingSince')
        field.accessible = true
        field.get(svc) as AtomicLong
    }

    private static MonitorResult newResult() {
        new MonitorResult(monitor: new Monitor(code: 'xhDbConnectionMonitor'))
    }

    def 'opens and closes a new connection with the pool driver, URL, credentials and properties'() {
        given:
        def svc = new TestMonitorDefinitionService(testDataSource: driverPool())
        def result = newResult()

        when:
        svc.testNewDbConnection(result)

        then:
        RecordingDriver.lastUrl == 'jdbc:test:db'
        RecordingDriver.lastProps.user == 'appUser'
        RecordingDriver.lastProps.password == 'secret'
        RecordingDriver.lastProps.connectTimeout == '15000'
        RecordingDriver.closed
        !result.message
    }

    def 'does not change the pool dbProperties'() {
        given:
        def pool = driverPool()
        def svc = new TestMonitorDefinitionService(testDataSource: pool)

        when:
        svc.testNewDbConnection(newResult())

        then:
        pool.dbProperties == [connectTimeout: '15000'] as Properties
    }

    def 'throws when the database rejects the new connection'() {
        given:
        RecordingDriver.onConnect = { throw new SQLException('Access denied for user') }
        def svc = new TestMonitorDefinitionService(testDataSource: driverPool())

        when:
        svc.testNewDbConnection(newResult())

        then:
        def ex = thrown(SQLException)
        ex.message == 'Access denied for user'
    }

    def 'throws when the driver does not accept the URL'() {
        given:
        RecordingDriver.onConnect = { null }
        def svc = new TestMonitorDefinitionService(testDataSource: driverPool())

        when:
        svc.testNewDbConnection(newResult())

        then:
        thrown(RuntimeException)
    }

    def 'uses DriverManager when the pool has no driver class name, as Tomcat does'() {
        given:
        def driver = new RecordingDriver()
        DriverManager.registerDriver(driver)
        def pool = driverPool().tap { driverClassName = null }
        def svc = new TestMonitorDefinitionService(testDataSource: pool)

        when:
        svc.testNewDbConnection(newResult())

        then:
        RecordingDriver.lastUrl == 'jdbc:test:db'
        RecordingDriver.lastProps.user == 'appUser'
        RecordingDriver.closed

        cleanup:
        DriverManager.deregisterDriver(driver)
    }

    def 'fails at once while an earlier new connection is still pending, then recovers'() {
        given:
        def svc = new TestMonitorDefinitionService(testDataSource: driverPool())
        Throwable overlapError = null
        RecordingDriver.onConnect = {
            // Simulate a second monitor run while this connect is still in progress.
            try { svc.testNewDbConnection(newResult()) } catch (Throwable e) { overlapError = e }
            [close: {}] as Connection
        }

        when:
        svc.testNewDbConnection(newResult())

        then:
        overlapError instanceof RuntimeException
        overlapError.message.startsWith('New connection from an earlier run has not completed')

        when: 'the pending attempt completes, the next run connects again'
        RecordingDriver.reset()
        svc.testNewDbConnection(newResult())

        then:
        RecordingDriver.closed
    }

    def 'replaces a pending attempt once it is stale'() {
        given:
        def svc = new TestMonitorDefinitionService(testDataSource: driverPool())
        pendingSince(svc).set(currentTimeMillis() - 11 * MINUTES)

        when:
        svc.testNewDbConnection(newResult())

        then:
        RecordingDriver.closed
        pendingSince(svc).get() == 0
    }

    def 'a stale attempt that returns late does not clear the marker of a newer attempt'() {
        given:
        def svc = new TestMonitorDefinitionService(testDataSource: driverPool())
        def newerSince = currentTimeMillis() + 1000
        RecordingDriver.onConnect = {
            // Simulate a newer run that took over while this connect hung.
            pendingSince(svc).set(newerSince)
            [close: {}] as Connection
        }

        when:
        svc.testNewDbConnection(newResult())

        then:
        pendingSince(svc).get() == newerSince
    }

    def 'clears the pending flag when the connect fails'() {
        given:
        def svc = new TestMonitorDefinitionService(testDataSource: driverPool())
        RecordingDriver.onConnect = { throw new SQLException('Access denied for user') }

        when:
        svc.testNewDbConnection(newResult())

        then:
        thrown(SQLException)

        when:
        RecordingDriver.reset()
        svc.testNewDbConnection(newResult())

        then:
        RecordingDriver.closed
    }

    def 'skips with a message when the pool does not connect with a driver URL'() {
        given:
        def svc = new TestMonitorDefinitionService(testDataSource: dataSource)
        def result = newResult()

        when:
        svc.testNewDbConnection(result)

        then:
        RecordingDriver.lastUrl == null
        result.message.startsWith('New connection test skipped')

        where:
        dataSource << [
            Mock(DataSource),
            driverPool().tap { dataSourceJNDI = 'java:comp/env/jdbc/app' },
            driverPool().tap { url = null }
        ]
    }
}
