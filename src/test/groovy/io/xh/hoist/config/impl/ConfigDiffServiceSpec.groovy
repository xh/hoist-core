/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.config.impl

import grails.testing.gorm.DataTest
import grails.testing.services.ServiceUnitTest
import grails.validation.ValidationException
import io.xh.hoist.config.AppConfig
import io.xh.hoist.test.HoistUnitTest
import spock.lang.Specification

/**
 * Tests {@link ConfigDiffService} against an in-memory {@link AppConfig} table. The Admin Console
 * calls it to copy configs from another environment into this one.
 */
class ConfigDiffServiceSpec extends Specification implements ServiceUnitTest<ConfigDiffService>, DataTest, HoistUnitTest {

    Class[] getDomainClassesToMock() { [AppConfig] }

    def setup() {
        service.trackService = testTrackService
        config('changed', 'string', 'old')
        config('retired', 'string', 'x')
        loginAs('admin')
    }

    def 'creates, updates and deletes configs to match the given values'() {
        when:
        service.applyRemoteValues([
            [name: 'added', remoteValue: [name: 'added', valueType: 'int', value: '5', groupName: 'App']],
            [name: 'changed', remoteValue: [name: 'changed', valueType: 'string', value: 'new', groupName: 'App']],
            [name: 'retired', remoteValue: null]
        ])

        then:
        AppConfig.findByName('added').value == '5'
        AppConfig.findByName('added').lastUpdatedBy == 'admin'
        AppConfig.findByName('changed').value == 'new'
        AppConfig.findByName('changed').lastUpdatedBy == 'admin'
        !AppConfig.findByName('retired')
    }

    def 'accepts a typed value, as the Admin Console sends for int and bool configs'() {
        when:
        service.applyRemoteValues([
            [name: 'limit', remoteValue: [name: 'limit', valueType: 'int', value: 50000, groupName: 'App']],
            [name: 'enabled', remoteValue: [name: 'enabled', valueType: 'bool', value: true, groupName: 'App']]
        ])

        then:
        AppConfig.findByName('limit').value == '50000'
        AppConfig.findByName('enabled').value == 'true'
    }

    def 'records one audit entry that names each config it changed'() {
        when:
        service.applyRemoteValues([
            [name: 'added', remoteValue: [name: 'added', valueType: 'int', value: '5', groupName: 'App']],
            [name: 'changed', remoteValue: [name: 'changed', valueType: 'string', value: 'new', groupName: 'App']],
            [name: 'retired', remoteValue: null]
        ])

        then:
        with(testTrackService.lastTracked) {
            category == 'Audit'
            msg == 'Applied 3 config changes from another environment'
            data == [created: ['added'], updated: ['changed'], deleted: ['retired']]
        }
    }

    def 'rejects a value that is not valid for its type'() {
        when:
        service.applyRemoteValues([
            [name: 'changed', remoteValue: [name: 'changed', valueType: 'int', value: 'not a number', groupName: 'App']]
        ])

        then:
        thrown(ValidationException)
    }

    private AppConfig config(String name, String valueType, String value) {
        new AppConfig(name: name, valueType: valueType, value: value, groupName: 'App', lastUpdatedBy: 'test')
            .save(flush: true, failOnError: true)
    }
}
