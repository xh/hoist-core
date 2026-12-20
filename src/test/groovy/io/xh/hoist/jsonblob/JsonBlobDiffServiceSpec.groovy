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
import spock.lang.Specification

/**
 * Tests {@link JsonBlobDiffService} against an in-memory {@link JsonBlob} table. The Admin Console
 * calls it to copy JSON blobs from another environment into this one. A blob is matched on its
 * type, owner, name and archived date together.
 */
class JsonBlobDiffServiceSpec extends Specification implements ServiceUnitTest<JsonBlobDiffService>, DataTest, HoistUnitTest {

    Class[] getDomainClassesToMock() { [JsonBlob] }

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
        testTrackService.lastTracked.data == [created: [], updated: ['layout'], deleted: []]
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

    def 'rejects a value that is not JSON'() {
        when:
        service.applyRemoteValues([
            [type: 'grid', owner: 'alice', name: 'layout', archivedDate: 0, remoteValue: [value: 'not json']]
        ])

        then:
        thrown(ValidationException)
    }

    private JsonBlob blob(String name, String owner, String value) {
        new JsonBlob(type: 'grid', name: name, owner: owner, value: value, lastUpdatedBy: 'test')
            .save(flush: true, failOnError: true)
    }
}
