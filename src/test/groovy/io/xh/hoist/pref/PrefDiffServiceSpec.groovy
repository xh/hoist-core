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

    // Hoist apps run with this GORM setting, from ApplicationConfig.
    Closure doWithConfig() {{ config -> config.setAt('grails.gorm.failOnError', true) }}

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
        testTrackService.tracked == [
            [msg: "Updated preference 'pageSize' from another environment", category: 'Audit',
             data: [change: 'updated', name: 'pageSize', source: null]]
        ]
    }

    def 'records the source of each preference in the audit entry'() {
        when:
        service.applyRemoteValues([
            [name: 'pageSize', source: 'UAT',
             remoteValue: [name: 'pageSize', type: 'int', defaultValue: '50', groupName: 'App']],
            [name: 'theme', source: 'Production',
             remoteValue: [name: 'theme', type: 'string', defaultValue: 'dark', groupName: 'App']]
        ])

        then:
        testTrackService.tracked == [
            [msg: "Updated preference 'pageSize' from UAT", category: 'Audit',
             data: [change: 'updated', name: 'pageSize', source: 'UAT']],
            [msg: "Created preference 'theme' from Production", category: 'Audit',
             data: [change: 'created', name: 'theme', source: 'Production']]
        ]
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
