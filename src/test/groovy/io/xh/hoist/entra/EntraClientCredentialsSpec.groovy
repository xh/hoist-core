/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.entra

import com.microsoft.aad.msal4j.IClientAssertion
import com.microsoft.aad.msal4j.IClientCertificate
import com.microsoft.aad.msal4j.MsalClientException
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path

class EntraClientCredentialsSpec extends Specification {

    @TempDir
    Path tempDir

    def 'uses a client assertion ahead of any other credential'() {
        when: 'the bundle is invalid, so reading it would throw'
        def creds = EntraClientCredentials.create('not-a-bundle', null, 'secret', { 'jwt' })

        then:
        creds.authMode == 'clientAssertion'
        creds.credential instanceof IClientAssertion
        creds.certificateStats == null
    }

    def 'accepts a provider that returns a GString'() {
        given:
        def token = 'jwt'
        def creds = EntraClientCredentials.create(null, null, null, { "$token" })

        expect:
        (creds.credential as IClientAssertion).assertion() == 'jwt'
    }

    def 'rejects a provider that returns an object that is not a string'() {
        when:
        (EntraClientCredentials.create(null, null, null, { [token: 'jwt'] }).credential as IClientAssertion).assertion()

        then:
        def e = thrown(MsalClientException)
        e.message.contains('must return a String')
    }

    def 'uses a certificate ahead of a client secret'() {
        when:
        def creds = EntraClientCredentials.create(createPfx('changeit'), 'changeit', 'secret')

        then:
        creds.authMode == 'certificate'
        creds.credential instanceof IClientCertificate
        creds.certificateStats.subject == 'CN=hoist-test'
    }

    /** Base64 PKCS#12 bundle holding a new self-signed certificate, created with the JDK's keytool. */
    private String createPfx(String password) {
        def file = tempDir.resolve('test.pfx').toFile(),
            keytool = new File(System.getProperty('java.home'), 'bin/keytool').path,
            proc = [
                keytool, '-genkeypair', '-alias', 'test', '-keyalg', 'RSA', '-keysize', '2048',
                '-dname', 'CN=hoist-test', '-storetype', 'PKCS12', '-storepass', password,
                '-keystore', file.path
            ].execute()
        proc.waitForProcessOutput()
        assert proc.exitValue() == 0
        file.bytes.encodeBase64().toString()
    }
}
