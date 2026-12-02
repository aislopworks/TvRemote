package io.github.aislopworks.tvremote.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.aislopworks.tvremote.core.androidtv.TlsIdentity
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.X509KeyManager
import javax.security.auth.x500.X500Principal

/**
 * This phone's long-lived TLS identity for Android TV pairing, kept in the Android Keystore so the
 * private key never leaves the device. The TV remembers the certificate when it pairs, so the key
 * is generated once and reused for every Android TV.
 */
object AndroidTvIdentity {

    private const val ALIAS = "tvremote_androidtv_client_v1"
    private const val KEYSTORE = "AndroidKeyStore"

    @Volatile
    private var cached: TlsIdentity? = null

    @Synchronized
    fun get(): TlsIdentity {
        cached?.let { return it }
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(ALIAS)) generate()
        val privateKey = keyStore.getKey(ALIAS, null) as PrivateKey
        val certificate = keyStore.getCertificate(ALIAS) as X509Certificate
        val keyManager = SingleKeyManager(ALIAS, privateKey, arrayOf(certificate))
        return TlsIdentity(keyManager, certificate).also { cached = it }
    }

    private fun generate() {
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setKeySize(2048)
                // TLS signs with whichever of these the TV negotiates (PKCS#1 for TLS 1.2, PSS for 1.3).
                .setDigests(
                    KeyProperties.DIGEST_NONE,
                    KeyProperties.DIGEST_SHA1,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512,
                )
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setCertificateSubject(X500Principal("CN=Couch Remote"))
                .setCertificateSerialNumber(BigInteger.valueOf(System.currentTimeMillis()))
                .build(),
        )
        // Android creates the self-signed certificate for us when the key pair is generated.
        generator.generateKeyPair()
    }

    /** An X509KeyManager that always offers our one client certificate. */
    private class SingleKeyManager(
        private val alias: String,
        private val privateKey: PrivateKey,
        private val chain: Array<X509Certificate>,
    ) : X509KeyManager {
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = alias
        override fun getCertificateChain(alias: String?) = chain
        override fun getPrivateKey(alias: String?) = privateKey
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(alias)
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    }
}
