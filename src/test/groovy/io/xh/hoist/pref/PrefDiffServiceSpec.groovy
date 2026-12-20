/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.pref

import grails.testing.gorm.DataTest
import grails.testing.services.ServiceUnitTest
import grails.validation.ValidationException
import io.xh.hoist.test.HoistUnitTest
import spock.lang.Specification

/**
 * Tests {@link PrefDiffService} against an in-memory {@link Preference} table. The Admin Console
 * calls it to copy preference definitions from another environment into this one.
 */
class PrefDiffServiceSpec extends Specification implements ServiceUnitTest<PrefDiffService>, DataTest, HoistUnitTest {

    Class[] getDomainClassesToMock() { [Preference, UserPreference] }

    def setup() {
        service.trackService = testTrackService
        new Preference(name: 'pageSize', type: 'int', defaultValue: '25', groupName: 'App', lastUpdatedBy: 'test')
            .save(flush: true, failOnError: true)
        loginAs('admin')
    }

    def 'updates a preference to match the given values, and records an audit entry'() {
        when:
        service.applyRemoteValues([
            [name: 'pageSize', remoteValue: [name: 'pageSize', type: 'int', defaultValue: '50', groupName: 'App']]
        ])

        then:
        Preference.findByName('pageSize').defaultValue == '50'

        and:
        with(testTrackService.lastTracked) {
            category == 'Audit'
            data == [created: [], updated: ['pageSize'], deleted: []]
        }
    }

    def 'rejects a default value that is not valid for its type'() {
        when:
        service.applyRemoteValues([
            [name: 'pageSize', remoteValue: [name: 'pageSize', type: 'int', defaultValue: 'lots', groupName: 'App']]
        ])

        then:
        thrown(ValidationException)
        testTrackService.lastTracked == null
    }
}
