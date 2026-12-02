package com.palash.flagship

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.conscrypt.Conscrypt
import sun.security.x509.*
import java.io.File
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.*
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random
import kotlin.coroutines.resume

/** Talks to this phone's own adbd over Wireless debugging (127.0.0.1). Keys persist, so you pair only once. */
class AdbManager private constructor(ctx: Context) : AbsAdbConnectionManager() {
    private val pk: PrivateKey
    private val cert: Certificate

    init {
        api = Build.VERSION.SDK_INT
        runCatching { Security.insertProviderAt(Conscrypt.newProvider(), 1) }
        val kf = File(ctx.filesDir, "adb_key.pk8")
        val cf = File(ctx.filesDir, "adb_cert.der")
        var k: PrivateKey? = null
        var c: Certificate? = null
        if (kf.exists() && cf.exists()) runCatching {
            k = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
            c = CertificateFactory.getInstance("X.509").generateCertificate(cf.inputStream())
        }
        if (k == null || c == null) {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
            val alg = "SHA512withRSA"
            val name = X500Name("CN=00")
            val from = Date()
            val to = Date(System.currentTimeMillis() + 10L * 365 * 86400000)
            val ext = CertificateExtensions().apply {
                set("SubjectKeyIdentifier", SubjectKeyIdentifierExtension(KeyIdentifier(kp.public).identifier))
                set("PrivateKeyUsage", PrivateKeyUsageExtension(from, to))
            }
            val info = X509CertInfo().apply {
                set("version", CertificateVersion(2))
                set("serialNumber", CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE))
                set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(alg)))
                set("subject", CertificateSubjectName(name))
                set("issuer", CertificateIssuerName(name))
                set("key", CertificateX509Key(kp.public))
                set("validity", CertificateValidity(from, to))
                set("extensions", ext)
            }
            val x = X509CertImpl(info).also { it.sign(kp.private, alg) }
            kf.writeBytes(kp.private.encoded)
            cf.writeBytes(x.encoded)
            k = kp.private
            c = x
        }
        pk = k!!
        cert = c!!
    }

    override fun getPrivateKey(): PrivateKey = pk
    override fun getCertificate(): Certificate = cert
    override fun getDeviceName(): String = "FlagshipToggles"

    companion object {
        @Volatile private var inst: AdbManager? = null
        fun get(ctx: Context): AdbManager =
            inst ?: synchronized(this) { inst ?: AdbManager(ctx.applicationContext).also { inst = it } }

        private fun isLocal(a: InetAddress): Boolean =
            a.isLoopbackAddress || NetworkInterface.getNetworkInterfaces().toList()
                .any { ni -> ni.inetAddresses.toList().contains(a) }

        /** Finds this phone's current wireless-debugging connect port via mDNS (it changes every time). */
        suspend fun discoverConnectPort(ctx: Context, timeoutMs: Long = 8000): Int? = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Int> { cont ->
                val nsd = ctx.getSystemService(NsdManager::class.java)
                lateinit var l: NsdManager.DiscoveryListener
                l = object : NsdManager.DiscoveryListener {
                    override fun onServiceFound(s: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        nsd.resolveService(s, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(s: NsdServiceInfo, e: Int) {}
                            override fun onServiceResolved(r: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                if (isLocal(r.host) && cont.isActive) {
                                    cont.resume(r.port)
                                    runCatching { nsd.stopServiceDiscovery(l) }
                                }
                            }
                        })
                    }
                    override fun onServiceLost(s: NsdServiceInfo) {}
                    override fun onDiscoveryStarted(t: String) {}
                    override fun onDiscoveryStopped(t: String) {}
                    override fun onStartDiscoveryFailed(t: String, e: Int) {}
                    override fun onStopDiscoveryFailed(t: String, e: Int) {}
                }
                nsd.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, l)
                cont.invokeOnCancellation { runCatching { nsd.stopServiceDiscovery(l) } }
            }
        }
    }
}
