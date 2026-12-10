/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.monitor.provided

import grails.gorm.transactions.ReadOnly
import grails.gorm.transactions.Transactional
import groovy.sql.Sql
import io.xh.hoist.BaseService
import io.xh.hoist.config.ConfigSpec
import io.xh.hoist.monitor.Monitor
import io.xh.hoist.monitor.MonitorResult
import io.xh.hoist.monitor.MonitorSpec
import org.apache.tomcat.jdbc.pool.ClassLoaderUtil
import org.apache.tomcat.jdbc.pool.PooledConnection

import javax.sql.DataSource
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicLong

import static io.xh.hoist.monitor.MonitorMetricType.Ceil
import io.xh.hoist.util.Utils
import io.xh.hoist.track.TrackLog

import static io.xh.hoist.monitor.MonitorStatus.FAIL
import static io.xh.hoist.monitor.MonitorStatus.INACTIVE
import static io.xh.hoist.util.DataSourceUtils.findPooledDataSource
import static io.xh.hoist.util.DateTimeUtils.MINUTES
import static io.xh.hoist.util.DateTimeUtils.SECONDS
import static java.lang.System.currentTimeMillis

/**
 * Optional default implementation of MonitorDefinitionService for applications that wish to
 * leverage Hoist's built-in, database-backed monitoring and its associated Admin Console UI.
 *
 * Applications using this default implementation must either:
 *
 *  1) Define a `MonitorDefinitionService` class that extends this class.
 *     Allows for overriding its protected methods to customize behavior.
 *
 *  2) Register this class directly as `monitorDefinitionService` via `resources.groovy`,
 *     if no app-specific monitors are required.
 */
class DefaultMonitorDefinitionService extends BaseService {

    def getClusterObjectsService() { Utils.appContext.clusterObjectsService }
    def getConfigService() { Utils.configService }
    def getDataSource() {Utils.dataSource}
    def getLdapService() { Utils.ldapService}
    def getMemoryMonitoringService() { Utils.appContext.memoryMonitoringService}
    def getTrackLogAdminService() { Utils.appContext.trackLogAdminService}

    /** Start time of a new DB connection attempt still in progress, or 0 if none. */
    private final AtomicLong newDbConnectionPendingSince = new AtomicLong(0)
    private static final long NEW_DB_CONNECTION_STALE_MS = 10 * MINUTES

    void init() {
        ensureRequiredConfigAndMonitorsCreated()
    }

    def xhMemoryMonitor(MonitorResult result) {
        if (!memoryMonitoringService.enabled) {
            result.status = INACTIVE
            return
        }

        def aggregate = result.getParam('aggregate', 'avg')
        if (!(aggregate in ['avg', 'max'])) {
            throw new RuntimeException("Invalid aggregate parameter: $aggregate")
        }

        def lookback = result.getRequiredParam('lookbackMinutes') * MINUTES,
            cutoffTime = currentTimeMillis() - lookback,
            snapshots = memoryMonitoringService.snapshots.findAll {it.key > cutoffTime}.values()

        if (!snapshots) {
            result.metric = 0
            return
        }

        result.metric = aggregate == 'avg'
            ? snapshots.average{it.usedPctMax}.round(2)
            : snapshots.max{it.usedPctMax}.usedPctMax
    }

    @ReadOnly
    def xhClientErrorsMonitor(MonitorResult result) {
        def lookback = result.getRequiredParam('lookbackMinutes') * MINUTES,
            cutoffDate = new Date(currentTimeMillis() - lookback)

        result.metric = TrackLog.countByDateCreatedGreaterThanAndCategory(cutoffDate, 'Client Error')
    }

    @ReadOnly
    def xhLoadTimeMonitor(MonitorResult result) {
        if (!trackLogAdminService.enabled) {
            result.status = INACTIVE
            return
        }

        def lookback = result.getRequiredParam('lookbackMinutes') * MINUTES,
            cutoffDate = new Date(currentTimeMillis() - lookback),
            logs = TrackLog.findAllByDateCreatedGreaterThanAndElapsedIsNotNull(cutoffDate)

        result.metric = logs ? logs.max{it.elapsed}.elapsed / SECONDS : 0
    }

    def xhDbConnectionMonitor(MonitorResult result) {
        def startTime = currentTimeMillis()
        Sql sql = new Sql(dataSource)
        try {
            // Support configurable table name for edge case where XH tables are in a custom schema.
            def tableName = result.getParam('tableName', 'xh_monitor')
            sql.rows("SELECT * FROM ${Sql.expand(tableName)} WHERE code = 'xhDbConnectionMonitor'")
        } finally {
            sql.close()
        }

        // Metric times the pooled query only. The new connection is a pass/fail check.
        result.metric = currentTimeMillis() - startTime

        if (result.getParam('testNewConnection', true)) testNewDbConnection(result)
    }

    def xhLdapServiceConnectionMonitor(MonitorResult result) {
        if (!ldapService.enabled) {
            result.status = INACTIVE
            return
        }

        def startTime = currentTimeMillis(),
            queryUser = result.getRequiredParam('queryUser'),
            user = ldapService.lookupUser(queryUser)

        if (!user) {
            result.message = "Failed to find expected user: ${result.params.queryUser}"
            result.status = FAIL
        }

        result.metric = currentTimeMillis() - startTime
    }

    def xhClusterBreaksMonitor(MonitorResult result) {
        if (!clusterService.getMultiInstanceEnabled()) {
            result.status = INACTIVE
            result.message = 'Multi-instance mode not enabled'
            return
        }

        def rpt = clusterObjectsService.getClusterObjectsReport()
        result.metric = rpt.breaks.size()
    }

    /**
     * Open a new physical connection to the primary database, outside the connection pool, with
     * the pool's own driver, URL and credentials. Throws if the database rejects the connection.
     *
     * A query through the pool can succeed long after the database stops accepting new logins,
     * e.g. after a password change, because the pool reuses connections it opened earlier. The
     * app then fails only when those connections age out. This check finds the problem early.
     */
    protected void testNewDbConnection(MonitorResult result) {
        // Read from PoolConfiguration - the pool DataSource itself masks the password.
        def pool = findPooledDataSource(dataSource as DataSource)?.poolProperties
        if (!pool || pool.dataSource || pool.dataSourceJNDI || !pool.url) {
            result.message = 'New connection test skipped - primary DataSource is not a driver-based Tomcat JDBC pool.'
            return
        }

        // The monitor timeout stops waiting for a hung connect, but cannot stop its thread.
        // Allow one attempt at a time, so a database that does not answer does not pile up
        // threads. Let a new attempt replace one that is stale, so the monitor can recover.
        def now = currentTimeMillis(),
            pendingSince = newDbConnectionPendingSince.get()
        if (
            (pendingSince && now - pendingSince < NEW_DB_CONNECTION_STALE_MS) ||
            !newDbConnectionPendingSince.compareAndSet(pendingSince, now)
        ) {
            throw new RuntimeException('New connection from an earlier run has not completed - database may not be answering.')
        }
        try {
            // Mirror Tomcat's PooledConnection.connectUsingDriver().
            def props = new Properties()
            if (pool.dbProperties) props.putAll(pool.dbProperties)
            if (pool.username != null) props.setProperty('user', pool.username)
            if (pool.password != null) props.setProperty('password', pool.password)

            Connection conn
            if (pool.driverClassName) {
                def driverClass = ClassLoaderUtil.loadClass(
                    pool.driverClassName,
                    PooledConnection.classLoader,
                    Thread.currentThread().contextClassLoader
                )
                conn = (driverClass.getConstructor().newInstance() as Driver).connect(pool.url, props)
                if (!conn) throw new RuntimeException("JDBC driver ${pool.driverClassName} did not accept the configured URL.")
            } else {
                conn = DriverManager.getConnection(pool.url, props)
            }
            conn.close()
        } finally {
            // Clear only our own marker - a stale attempt that returns late must not clear a newer one.
            newDbConnectionPendingSince.compareAndSet(now, 0)
        }
    }

    /**
     * Ensure that the required soft-config entry for this service has been created, along with a
     * minimal set of required Hoist monitors. Called by init() on app startup.
     */
    protected void ensureRequiredConfigAndMonitorsCreated() {
        configService.ensureRequiredConfigsCreated([
            new ConfigSpec(
                name: 'xhMonitorConfig',
                valueType: 'json',
                defaultValue: [
                    monitorRefreshMins: 5,
                    monitorStartupDelayMins: 1,
                    warnNotifyThreshold: 5,
                    failNotifyThreshold: 2,
                    monitorRepeatNotifyMins: 60
                ],
                groupName: 'xh.io',
                note: 'Configures server-side status monitors and their notifications. `warnNotifyThreshold` and `failNotifyThreshold` are the number of consecutive refresh cycles a monitor must spend in that status before alerting.'
            )
        ])

        ensureRequiredMonitorsCreated([
            new MonitorSpec(
                code: 'xhMemoryMonitor',
                name: 'Avg Heap Usage % (Last 30m)',
                metricType: Ceil,
                metricUnit: '%',
                warnThreshold: 75,
                failThreshold: 90,
                active: true,
                params: '{\n\t"lookbackMinutes": 30,\n\t"aggregate": "avg"\n}',
                notes: 'Reports the largest heap usage in the last {lookbackMinutes} minutes.\n'
                        + 'Set "aggregate" to "avg" to report average heap usage (default).\n'
                        + 'Set "aggregate" to "max" to report the largest heap usage.'
            ),
            new MonitorSpec(
                code: 'xhClientErrorsMonitor',
                name: 'Client Errors (Last 30m)',
                metricType: Ceil,
                metricUnit: 'errors',
                warnThreshold: 1,
                failThreshold: 10,
                active: true,
                primaryOnly: true,
                params: '{\n\t"lookbackMinutes": 30\n}',
                notes: 'Reports count of client (UI) errors in the last {lookbackMinutes} minutes.'
            ),
            new MonitorSpec(
                code: 'xhLoadTimeMonitor',
                name: 'Max Load Time (Last 30m)',
                metricType: Ceil,
                metricUnit: 's',
                warnThreshold: 30,
                failThreshold: 60,
                active: true,
                primaryOnly: true,
                params: '{\n\t"lookbackMinutes": 30\n}',
                notes: 'Reports the longest tracked event in the last {lookbackMinutes} minutes.'
            ),
            new MonitorSpec(
                code: 'xhDbConnectionMonitor',
                name: 'DB Connection Time',
                metricType: Ceil,
                warnThreshold: 5000,
                failThreshold: 10000,
                metricUnit: 'ms',
                active: true,
                notes: 'Reports time taken to query primary application database with a trivial select statement.\n'
                        + 'Then opens a new connection outside the connection pool, and fails if the database rejects it.\n'
                        + 'This catches rejected logins (e.g. a changed password) that the pool can hide for hours.\n'
                        + 'Set "testNewConnection" to false to skip the new connection.'
            ),
            new MonitorSpec(
                code: 'xhLdapServiceConnectionMonitor',
                name: 'LDAP Connection Time',
                metricType: Ceil,
                warnThreshold: 5000,
                failThreshold: 10000,
                metricUnit: 'ms',
                active: true,
                params: '{\n\t"queryUser": "admin"\n}',
                notes: 'Reports time taken to query Hoist LdapService for the configured user, to test connectivity to an external directory (if enabled).'
            ),
            new MonitorSpec(
                code: 'xhClusterBreaksMonitor',
                name: 'Multi-Instance Discrepancies',
                metricType: Ceil,
                warnThreshold: 0,
                failThreshold: 1,
                metricUnit: 'breaks',
                active: true,
                notes: 'Queries the status of all distributed objects across a cluster and alerts if any breaks (discrepancies between comparable stats on an object) are reported across any instances.'
            )
        ])
    }

    /**
     * Check a list of core monitors provided for Hoist/application monitors - ensuring that these
     * monitors are present. Will create missing monitors with supplied default values if not found.
     *
     * May be called within an implementation of ensureRequiredConfigAndMonitorsCreated().
     *
     * @param monitorSpecs - List of {@link MonitorSpec} defining the required monitors.
     */
    @Transactional
    void ensureRequiredMonitorsCreated(List<MonitorSpec> monitorSpecs) {
        monitorSpecs = monitorSpecs.collect {
            it instanceof MonitorSpec ? it : new MonitorSpec(it as Map)
        }

        List<Monitor> currMonitors = Monitor.list()
        int created = 0

        monitorSpecs.each {spec ->
            try {
                Monitor currMonitor = currMonitors.find { it.code == spec.code }
                if (!currMonitor) {
                    new Monitor(spec.properties).save()
                    logWarn(
                        "Required status monitor ${spec.name} missing and created with default value",
                        'verify default is appropriate for this application'
                    )
                    created++
                }
            } catch (Throwable e) {
                logError("Failed to create required status monitor ${spec.name}", e)
            }
        }
        logDebug("Validated presense of ${monitorSpecs.size()} required status monitors", "created $created")
    }
}
