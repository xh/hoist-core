/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.ldap

import grails.testing.services.ServiceUnitTest
import io.xh.hoist.telemetry.trace.TraceContextService
import io.xh.hoist.test.HoistUnitTest
import org.apache.directory.api.ldap.model.cursor.EntryCursor
import org.apache.directory.api.ldap.model.filter.BranchNode
import org.apache.directory.api.ldap.model.filter.ExprNode
import org.apache.directory.api.ldap.model.filter.FilterParser
import org.apache.directory.api.ldap.model.filter.SubstringNode
import org.apache.directory.ldap.client.api.LdapNetworkConnection
import spock.lang.Specification

/**
 * Tests the search filters that {@link LdapService} sends. A stub connection parses each filter with
 * the LDAP client's own parser, so assertions cover the values that a server would compare.
 */
class LdapServiceSpec extends Specification implements ServiceUnitTest<LdapServiceSpec.StubbedLdapService>, HoistUnitTest {

    static class StubbedLdapService extends LdapService {
        LdapNetworkConnection connection

        protected LdapNetworkConnection createConnection(String host) { connection }
    }

    // Parentheses, commas and backslashes are all legal in an AD group name.
    static final String DN = 'CN=Ops (EMEA)\\, West,DC=corp'

    private List<ExprNode> filters = [].asSynchronized()

    def setup() {
        defineService(TraceContextService)
        testConfigService.registerTypedConfig('xhLdapConfig', LdapConfig).setAll([
            xhLdapConfig: ldapConfig(false),
            xhLdapUsername: 'user',
            xhLdapPassword: 'pwd'
        ])
        service.connection = Stub(LdapNetworkConnection) {
            search(*_) >> { args ->
                filters << FilterParser.parse(args[1] as String)
                Stub(EntryCursor) { iterator() >> [].iterator() }
            }
        }
    }

    def 'escapes the DN or username in #label'() {
        given:
        testConfigService.set('xhLdapConfig', ldapConfig(matchingRule))

        when:
        query(service)

        then:
        filters
        filters.collectMany { values(it) }.every { it == expected }

        where:
        label                              | matchingRule | expected   | query
        'a group lookup'                   | false        | DN         | { it.lookupGroups([DN] as Set, true) }
        'a recursive member lookup'        | false        | DN         | { it.lookupGroupMembers(DN) }
        'a member lookup by matching rule' | true         | DN         | { it.lookupGroupMembers(DN) }
        'a user lookup'                    | false        | 'j*)(cn=*' | { it.lookupUser('j*)(cn=*') }
        'a login'                          | false        | 'j*)(cn=*' | { it.authenticate('j*)(cn=*', 'pwd') }
    }

    def 'searches for groups by a name with parentheses, and keeps * as a wildcard'() {
        when:
        service.findGroups('Ops*(EMEA)')

        then:
        def nodes = leaves(filters.first()).findAll { it instanceof SubstringNode } as List<SubstringNode>
        nodes*.attribute == ['sAMAccountName', 'cn']
        nodes*.any == [['Ops', '(EMEA)']] * 2
    }

    //------------------
    // Implementation
    //------------------
    private static Map ldapConfig(boolean useMatchingRuleInChain) {
        [
            enabled: true,
            useMatchingRuleInChain: useMatchingRuleInChain,
            servers: [[host: 'ldap', baseUserDn: 'DC=corp', baseGroupDn: 'DC=corp']]
        ]
    }

    private static List<ExprNode> leaves(ExprNode node) {
        node instanceof BranchNode ? node.children.collectMany { leaves(it) } : [node]
    }

    /** Values compared by a filter, other than the object type. */
    private static List<String> values(ExprNode filter) {
        leaves(filter).findAll { it.attribute != 'objectCategory' }.collect { new String(it.value.bytes, 'UTF-8') }
    }
}
