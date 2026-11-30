/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.cachedvalue


import com.hazelcast.topic.ITopic
import com.hazelcast.topic.Message
import com.hazelcast.topic.ReliableMessageListener
import groovy.transform.NamedParam
import groovy.transform.NamedVariant
import io.xh.hoist.AdminStats
import io.xh.hoist.BaseService
import io.xh.hoist.cluster.ClusterService
import io.xh.hoist.log.LogSupport
import io.xh.hoist.util.DateTimeUtils
import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.util.concurrent.TimeoutException

import static grails.async.Promises.task
import static io.xh.hoist.util.DateTimeUtils.asEpochMilli
import static io.xh.hoist.util.DateTimeUtils.intervalElapsed
import static java.lang.System.currentTimeMillis

/**
 * Similar to {@link io.xh.hoist.cache.Cache}, but a single value that can be read, written, and expired.
 * Like Cache, this object supports replication across the cluster.
 */
class CachedValue<V> implements LogSupport, AdminStats {

    /** Service using this object. */
    public final BaseService svc

    /** Unique name in the context of the service associated with this object. */
    public final String name

    /**
     * Closure { CachedValueEntry<V> -> Boolean } to determine if an entry should
     * be expired (optional).
     */
    public final Closure<Boolean> expireFn

    /**
     * Entry TTL as a duration in milliseconds (Long), or closure { void -> Long } to return the
     * same (optional). Measured from the entry's timestamp (see {@link #timestampFn}).
     * No effect if a custom expireFn is provided instead. If both null, entries will never expire.
     */
    public final Object expireTime

    /**
     * Closure { V -> Long | Date | Instant } to determine the timestamp of an entry (optional).
     * Must return a Long (as epochMillis), Date, or Instant.
     */
    public final Closure timestampFn

    /** True to replicate this cache across a cluster (default false). */
    public final boolean replicate

    /**
     * Handler closures { CachedValueChanged<V> -> void } to be called on change.
     *
     * Note that these handlers are always called *asynchronously*, via a Grails Promise, and never
     * inline within {@link #set}. This holds regardless of `replicate` and differs from
     * {@link io.xh.hoist.cache.Cache}, which calls its handlers synchronously when not clustered.
     *
     * Because dispatch is asynchronous, exceptions thrown by a handler will *not* propagate to the
     * caller of `set`. Do not write handlers or callers that depend on handlers having completed
     * once `set` returns. See docs/caching.md ("Change Handlers") for the full contract.
     */
    public final List<Closure> onChange = []


    private final String loggerName
    private final ITopic<CachedValueEntry<V>> topic
    private CachedValueEntry<V> entry

    /** @internal - do not construct directly - use {@link BaseService#createCachedValue}. */
    @NamedVariant
    CachedValue(
        @NamedParam(required = true) String name,
        @NamedParam(required = true) BaseService svc,
        @NamedParam Object expireTime = null,
        @NamedParam Closure expireFn = null,
        @NamedParam Closure timestampFn = null,
        @NamedParam Boolean replicate = false,
        @NamedParam Closure onChange = null
    ) {

        this.name = name
        this.svc = svc
        this.expireTime = expireTime
        this.expireFn = expireFn
        this.timestampFn = timestampFn
        this.replicate = replicate

        // Allow fine grain logging for this within namespace of owning service
        loggerName = "${svc.instanceLog.name}.CachedValue[$name]"
        entry = CachedValueEntry.createUninitializedCachedValueEntry(loggerName)

        topic = useCluster ? createUpdateTopic() : null
        if (onChange) {
            addChangeHandler(onChange)
        }
    }

    /** @returns the cached value. */
    V get() {
        if (shouldExpire(entry)) {
            set(null)
            return null
        }
        return entry.value
    }

    /** @returns the cached value, or calls the provided closure to create, cache, and return. */
    V getOrCreate(Closure<V> c) {
        V ret = entry.value
        if (ret == null || shouldExpire(entry)) {
            ret = c()
            set(ret)
        }
        return ret
    }

    /** Set the value. */
    void set(V value) {
        setInternal(new CachedValueEntry(value, loggerName), true)
    }

    /** Clear the value. */
    void clear() {
        set(null)
    }

    /**
     * @returns timestamp of the current entry as epochMillis. Returns 0 if the value has never
     *      been set - the uninitialized entry carries a zero timestamp, not a null one.
     */
    Long getTimestamp() {
        getEntryTimestamp(entry)
    }

    /**
     * Wait for the value to be populated. Most useful for a replicated CachedValue that another
     * instance is expected to populate, but works the same way when not replicated.
     * @param timeout, time in ms to wait.  -1 to wait indefinitely (not recommended).
     * @param interval, time in ms to wait between tests.
     * @param timeoutMessage, custom message associated with any timeout.
     */
    @NamedVariant
    void ensureAvailable(
        @NamedParam Long timeout = 30 * DateTimeUtils.SECONDS,
        @NamedParam Long interval = 1 * DateTimeUtils.SECONDS,
        @NamedParam String timeoutMessage = null
    ) {
        if (get() != null) return

        svc.withDebug("Waiting for CachedValue '$name'") {
            for (def startTime = currentTimeMillis(); !intervalElapsed(timeout, startTime); sleep(interval)) {
                if (get() != null) return
            }

            String msg = timeoutMessage ?: "Timed out after ${timeout}ms waiting for CachedValue '$name'"
            throw new TimeoutException(msg)
        }
    }
    /**
     * @param handler called on change with a {@link CachedValueChanged} object. Always called
     *      asynchronously - see {@link #onChange}.
     */
    void addChangeHandler(Closure handler) {
        onChange << handler
    }

    //-------------------
    // Implementation
    //-------------------
    synchronized void setInternal(CachedValueEntry newEntry, boolean publish) {
        if (newEntry.uuid == entry.uuid) return

        // Make the swap and put on topic.
        def oldEntry = entry
        entry = newEntry
        if (publish && topic) topic.publish(newEntry)

        // Fire event handlers
        if (onChange && oldEntry.value !== newEntry.value) {
            task {
                def change = new CachedValueChanged(this, oldEntry.value, newEntry.value)
                onChange.each { it.call(change) }
            }
        }
    }

    boolean asBoolean() {
        return get() != null
    }

    private boolean shouldExpire(CachedValueEntry<V> entry) {
        if (entry.value == null) return false
        if (expireFn) return expireFn(entry)

        if (expireTime) {
            Long timestamp = getEntryTimestamp(entry),
                 expire = (expireTime instanceof Closure ? expireTime.call() : expireTime) as Long
            return intervalElapsed(expire, timestamp)
        }
        return false
    }

    private Long getEntryTimestamp(CachedValueEntry<V> entry) {
        return timestampFn ? asEpochMilli(timestampFn(entry.value)) : entry.dateEntered
    }

    private ITopic<CachedValueEntry<V>> createUpdateTopic() {
        // Create a durable topic with room for just a single item
        // and register for all events, including replay of event before this instance existed.
        def ret = ClusterService.hzInstance.getReliableTopic('xhcachedvalue.' + svc.hzName(name))
        ret.addMessageListener(
            new ReliableMessageListener<CachedValueEntry<V>>() {
                void onMessage(Message<CachedValueEntry<V>> message) {
                    // Apply first, so that the diagnostic below can never cause a value to be lost.
                    setInternal(message.messageObject, false)

                    // Publishing member is null on replay of a message from a departed instance.
                    def member = message.publishingMember,
                        src = !member ? '[departed]' : member.localMember() ? '[self]' : member.getAttribute('instanceName')
                    logTrace("Received msg from $src", message.messageObject.uuid)
                }

                long retrieveInitialSequence() { return 0 }

                void storeSequence(long sequence) {}

                boolean isLossTolerant() { return true }

                boolean isTerminal(Throwable e) {
                    svc.logError("Error handling update message for CachedValue '$name'", e)
                    return false
                }
            }
        )
        return ret
    }

    private boolean getUseCluster() {
        return replicate && ClusterService.multiInstanceEnabled
    }

    Logger getInstanceLog() {
        LoggerFactory.getLogger(loggerName)
    }

    Map getAdminStats() {
        def val = get(),
            ret = [
                name     : name,
                type     : 'CachedValue',
                replicate: replicate,
                timestamp: timestamp
            ]
        if (val instanceof Collection || val instanceof Map) {
            ret.size = val.size()
        }
        return ret
    }

    List<String> getComparableAdminStats() {
        if (!replicate) return []
        def val = get(),
            ret = ['timestamp']
        if (val instanceof Collection || val instanceof Map) {
            ret << 'size'
        }
        return ret
    }
}
