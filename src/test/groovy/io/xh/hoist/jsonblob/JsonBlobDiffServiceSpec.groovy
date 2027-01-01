/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.jsonblob

import grails.testing.gorm.DataTest
import grails.testing.services.ServiceUnitTest
import grails.validation.ValidationException
import io.xh.hoist.test.HoistUnitTest
import io.xh.hoist.track.ActivityTrackingConfig
import spock.lang.Specification

import static io.xh.hoist.json.JSONSerializer.serialize

/**
 * Tests {@link JsonBlobDiffService} against an in-memory {@link JsonBlob} table. The Admin Console
 * calls it to copy JSON blobs from another environment into this one. A blob is matched on its
 * type, owner, name and archived date together.
 */
class JsonBlobDiffServiceSpec extends Specification implements ServiceUnitTest<JsonBlobDiffService>, DataTest, HoistUnitTest {

    Class[] getDomainClassesToMock() { [JsonBlob] }

    // Hoist apps run with this GORM setting, from ApplicationConfig.
    Closure doWithConfig() {{ config -> config.setAt('grails.gorm.failOnError', true) }}

    def setup() {
        service.trackService = testTrackService
        blob('layout', 'alice', '{"cols": 2}')
        blob('layout', null, '{"cols": 4}')
        loginAs('admin')
    }

    def 'updates only the blob that matches on type, owner, name and archived date'() {
        when:
        service.applyRemoteValues([
            [type: 'grid', owner: null, name: 'layout', archivedDate: 0, remoteValue: [value: '{"cols": 6}']]
        ])

        then:
        JsonBlob.findByOwnerIsNull().value == '{"cols": 6}'
        JsonBlob.findByOwner('alice').value == '{"cols": 2}'

        and:
        testTrackService.tracked*.data ==
            [[change: 'updated', type: 'grid', owner: null, name: 'layout', source: null]]
    }

    def 'records the type, owner, name and source of each blob in its audit entry'() {
        when:
        service.applyRemoteValues([
            [type: 'grid', owner: null, name: 'layout', archivedDate: 0, source: 'UAT',
             remoteValue: [value: '{"cols": 6}']],
            [type: 'grid', owner: 'alice', name: 'layout', archivedDate: 0, source: 'Production',
             remoteValue: null]
        ])

        then:
        testTrackService.tracked == [
            [msg: "Updated JSON blob 'layout' from UAT", category: 'Audit',
             data: [change: 'updated', type: 'grid', owner: null, name: 'layout', source: 'UAT']],
            [msg: "Deleted JSON blob 'layout' to match Production", category: 'Audit',
             data: [change: 'deleted', type: 'grid', owner: 'alice', name: 'layout', source: 'Production']]
        ]
    }

    def 'records one audit entry for each blob of a large sync, each within the data limit'() {
        given:
        def maxDataLength = new ActivityTrackingConfig([:]).maxDataLength
        def longName = 'n' * 255

        when:
        service.applyRemoteValues((1..50).collect {
            [type: 'grid', owner: "user$it".toString(), name: longName, archivedDate: 0, source: 'Production',
             remoteValue: [type: 'grid', owner: "user$it".toString(), name: longName, value: '{}']]
        })

        then:
        testTrackService.tracked.size() == 50
        testTrackService.tracked*.data*.owner == (1..50).collect { "user$it".toString() }
        testTrackService.tracked.every { serialize(it.data).size() < maxDataLength }
    }

    def 'creates a blob that has no match, and deletes one given no values'() {
        when:
        service.applyRemoteValues([
            [type: 'grid', owner: 'bob', name: 'layout', archivedDate: 0,
             remoteValue: [type: 'grid', owner: 'bob', name: 'layout', value: '{}']],
            [type: 'grid', owner: 'alice', name: 'layout', archivedDate: 0, remoteValue: null]
        ])

        then:
        JsonBlob.findByOwner('bob').lastUpdatedBy == 'admin'
        !JsonBlob.findByOwner('alice')
    }

    def 'ignores the derived archived key that the Admin Console sends'() {
        when:
        // `archived` is derived from `archivedDate`, so a blob has no property to bind it to.
        service.applyRemoteValues([
            [type: 'grid', owner: 'bob', name: 'layout', archivedDate: 0,
             remoteValue: [
                 type: 'grid', owner: 'bob', name: 'layout', value: '{}',
                 archived: false, archivedDate: 0
             ]]
        ])

        then:
        JsonBlob.findByOwner('bob').value == '{}'
    }

    def 'gives a created blob its own token when the values carry none'() {
        given:
        def existingTokens = JsonBlob.list()*.token

        when:
        service.applyRemoteValues([
            [type: 'grid', owner: 'bob', name: 'layout', archivedDate: 0,
             remoteValue: [type: 'grid', owner: 'bob', name: 'layout', value: '{}']]
        ])

        then:
        def token = JsonBlob.findByOwner('bob').token
        token
        !(token in existingTokens)
    }

    def 'keeps the token of an updated blob when the values carry none'() {
        given:
        def token = JsonBlob.findByOwner('alice').token

        when:
        service.applyRemoteValues([
            [type: 'grid', owner: 'alice', name: 'layout', archivedDate: 0, remoteValue: [value: '{"cols": 6}']]
        ])

        then:
        JsonBlob.findByOwner('alice').value == '{"cols": 6}'
        JsonBlob.findByOwner('alice').token == token
    }

    def 'rejects a value that is not JSON'() {
        when:
        service.applyRemoteValues([
            [type: 'grid', owner: 'alice', name: 'layout', archivedDate: 0, remoteValue: [value: 'not json']]
        ])

        then:
        thrown(ValidationException)
        testTrackService.lastTracked == null
    }

    private JsonBlob blob(String name, String owner, String value) {
        new JsonBlob(type: 'grid', name: name, owner: owner, value: value, lastUpdatedBy: 'test')
            .save(flush: true, failOnError: true)
    }
}
