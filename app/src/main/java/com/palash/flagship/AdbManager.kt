package com.palash.flagship

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.conscrypt.Conscrypt
import java.io.File
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.*
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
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
            val der = makeSelfSignedCert(kp)
            kf.writeBytes(kp.private.encoded)
            cf.writeBytes(der)
            k = kp.private
            c = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der))
        }
        pk = k!!
        cert = c!!
    }

    override fun getPrivateKey(): PrivateKey = pk
    override fun getCertificate(): Certificate = cert
    override fun getDeviceName(): String = "FlagshipToggles"

    companion object {

        // ---- minimal hand-made self-signed X.509 certificate (no extra library needed) ----
        private fun der(tag: Int, body: ByteArray): ByteArray {
            val n = body.size
            val len = when {
                n < 128 -> byteArrayOf(n.toByte())
                n < 256 -> byteArrayOf(0x81.toByte(), n.toByte())
                else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
            }
            return byteArrayOf(tag.toByte()) + len + body
        }

        private fun seq(vararg parts: ByteArray) = der(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })

        private fun utc(d: Date): ByteArray {
            val f = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            return der(0x17, f.format(d).toByteArray())
        }

        private fun makeSelfSignedCert(kp: KeyPair): ByteArray {
            val sigAlg = seq(
                der(0x06, byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)),
                byteArrayOf(0x05, 0x00)
            )
            val name = seq(der(0x31, seq(der(0x06, byteArrayOf(0x55, 0x04, 0x03)), der(0x0C, "adb".toByteArray()))))
            val from = Date()
            val to = Date(from.time + 10L * 365 * 86400000)
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE).toByteArray()
            val tbs = seq(
                der(0xA0, der(0x02, byteArrayOf(2))),
                der(0x02, serial),
                sigAlg,
                name,
                seq(utc(from), utc(to)),
                name,
                kp.public.encoded
            )
            val sig = Signature.getInstance("SHA256withRSA").run { initSign(kp.private); update(tbs); sign() }
            return seq(tbs, sigAlg, der(0x03, byteArrayOf(0) + sig))
        }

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
