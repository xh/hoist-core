/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.xh.hoist.log.LogSupportMarker
import io.xh.hoist.util.GormUtils
import org.grails.orm.hibernate.HibernateDatastore
import org.slf4j.LoggerFactory
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.support.TransactionTemplate

import java.util.concurrent.CyclicBarrier
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

/**
 * Support for specs that run concurrent writers against real Hibernate on an in-memory H2
 * database, so that unique indexes, row locks and version checks behave as in a deployed app.
 */
class ConcurrentWriteSupport {

    /**
     * Create a datastore for the given domain classes on a fresh, named in-memory H2 database.
     * `VALUE` is allowed as a column name, as `JsonBlob` uses it. Saves fail on error, as
     * configured for Hoist apps by `ApplicationConfig`. Second-level caching is off, as it would
     * otherwise try to reach a Hazelcast cluster.
     */
    static HibernateDatastore createH2Datastore(String dbName, Class... domainClasses) {
        new HibernateDatastore([
            'dataSource.url'                         : "jdbc:h2:mem:$dbName;LOCK_TIMEOUT=10000;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE".toString(),
            'dataSource.dbCreate'                    : 'create-drop',
            'grails.gorm.failOnError'                : true,
            'hibernate.cache.use_second_level_cache' : false,
            'hibernate.cache.use_query_cache'        : false,
            'hibernate.cache.region.factory_class'   : 'org.hibernate.cache.internal.NoCachingRegionFactory'
        ], domainClasses)
    }

    /**
     * Template for a transaction on a separate in-memory H2 database, with its own transaction
     * manager - as for an app that also uses a second datasource.
     */
    static TransactionTemplate createOtherTransactionTemplate(String dbName) {
        def dataSource = new DriverManagerDataSource("jdbc:h2:mem:$dbName;DB_CLOSE_DELAY=-1")
        new TransactionTemplate(new DataSourceTransactionManager(dataSource))
    }

    /**
     * Run the task on `count` threads of the pool, released together by a barrier, and return the
     * exceptions they threw. The task is passed the index of its thread.
     */
    static List<Throwable> runConcurrently(ExecutorService pool, int count, Closure task) {
        def barrier = new CyclicBarrier(count)
        List<Future> futures = (0..<count).collect { int i ->
            pool.submit {
                barrier.await()
                task.call(i)
            } as Future
        }
        futures.findResults { Future f ->
            try {
                f.get()
                return null
            } catch (Exception e) {
                return e.cause ?: e
            }
        }
    }

    /** Start recording what {@link GormUtils} logs, at DEBUG. Call `stop()` when done. */
    static RetryLog recordRetries() {
        new RetryLog()
    }

    static class RetryLog {
        private final Logger logger = (Logger) LoggerFactory.getLogger(GormUtils.name)
        private final Level prevLevel = logger.level
        private final ListAppender<ILoggingEvent> appender = new ListAppender<>()

        RetryLog() {
            appender.start()
            logger.addAppender(appender)
            logger.level = Level.DEBUG
        }

        /** Number of retries logged. */
        int getRetryCount() {
            messagesOf('Retrying write after conflict').size()
        }

        /** Attempts taken by each write that succeeded after one or more retries. */
        List<Integer> getAttemptsOfRetriedWrites() {
            messagesOf('Write succeeded after conflict').collect { (it.find { it instanceof Map } as Map).attempts as Integer }
        }

        /** Number of writes that gave up after the last attempt. */
        int getExhaustedCount() {
            messagesOf('Write failed - conflicts persisted').size()
        }

        void stop() {
            logger.detachAppender(appender)
            logger.level = prevLevel
        }

        private List<List> messagesOf(String msg) {
            List<ILoggingEvent> events = new ArrayList<>(appender.list)
            events.collect { (it.markerList?.find { it instanceof LogSupportMarker } as LogSupportMarker)?.messages }
                .findAll { it && it[0] == msg }
        }
    }
}
