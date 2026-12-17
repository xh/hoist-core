/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.admin

import org.apache.tomcat.jdbc.pool.DataSource as PooledDataSource
import org.apache.tomcat.jdbc.pool.PoolConfiguration
import spock.lang.Specification

import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.sql.DriverPropertyInfo
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.util.logging.Logger

/** Covers `ConnectionPoolMonitoringService.testNewConnection()`. The monitor's retry hold is in DbConnectionMonitorSpec. */
class ConnectionPoolNewConnectionSpec extends Specification {

    static class TestService extends ConnectionPoolMonitoringService {
        PooledDataSource testPool
        PoolConfiguration getPoolConfiguration() { testPool?.poolProperties }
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

    def 'opens and closes a new connection with the pool driver, URL, credentials and properties'() {
        given:
        def svc = new TestService(testPool: driverPool())

        when:
        svc.testNewConnection()

        then:
        RecordingDriver.lastUrl == 'jdbc:test:db'
        RecordingDriver.lastProps.user == 'appUser'
        RecordingDriver.lastProps.password == 'secret'
        RecordingDriver.lastProps.connectTimeout == '15000'
        RecordingDriver.closed
    }

    def 'does not change the pool dbProperties'() {
        given:
        def pool = driverPool()
        def svc = new TestService(testPool: pool)

        when:
        svc.testNewConnection()

        then:
        pool.dbProperties == [connectTimeout: '15000'] as Properties
    }

    def 'throws when the database rejects the new connection'() {
        given:
        RecordingDriver.onConnect = { throw new SQLException('Access denied for user') }
        def svc = new TestService(testPool: driverPool())

        when:
        svc.testNewConnection()

        then:
        def ex = thrown(SQLException)
        ex.message == 'Access denied for user'
    }

    def 'throws when the driver does not accept the URL'() {
        given:
        RecordingDriver.onConnect = { null }
        def svc = new TestService(testPool: driverPool())

        when:
        svc.testNewConnection()

        then:
        thrown(RuntimeException)
    }

    def 'uses DriverManager when the pool has no driver class name, as Tomcat does'() {
        given:
        def driver = new RecordingDriver()
        DriverManager.registerDriver(driver)
        def pool = driverPool().tap { driverClassName = null }
        def svc = new TestService(testPool: pool)

        when:
        svc.testNewConnection()

        then:
        RecordingDriver.lastUrl == 'jdbc:test:db'
        RecordingDriver.lastProps.user == 'appUser'
        RecordingDriver.closed

        cleanup:
        DriverManager.deregisterDriver(driver)
    }

    def 'cannot test, and throws without connecting, when the pool does not connect with a driver URL'() {
        given:
        def svc = new TestService(testPool: pool)

        expect:
        !svc.canTestNewConnection()

        when:
        svc.testNewConnection()

        then:
        def ex = thrown(RuntimeException)
        ex.message.startsWith('New connection test not supported')
        RecordingDriver.lastUrl == null

        where:
        pool << [
            null,
            driverPool().tap { dataSourceJNDI = 'java:comp/env/jdbc/app' },
            driverPool().tap { url = null }
        ]
    }
}
