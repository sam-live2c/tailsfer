package com.example.core.transport

import android.annotation.SuppressLint
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Generates an ephemeral ECDSA P-256 self-signed X.509 v3 certificate for `tailsfer.local`
 * and configures TLSv1.3 SSLContexts with ALPN `tailsfer/1` (matching `src/transport/quic.rs` & `tailsfer-send.rs`).
 */
object SelfSignedTls {
    fun createServerContext(): SSLContext {
        val keyPairGen = KeyPairGenerator.getInstance("EC")
        keyPairGen.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val keyPair = keyPairGen.generateKeyPair()

        val cert = generateSelfSignedX509(keyPair.public.encoded, keyPair.private)

        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null, null)
        val pass = "tailsfer".toCharArray()
        keyStore.setKeyEntry("tailsfer", keyPair.private, pass, arrayOf(cert))

        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, pass)

        val sslContext = SSLContext.getInstance("TLSv1.3")
        sslContext.init(kmf.keyManagers, null, SecureRandom())
        return sslContext
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    fun createClientContext(): SSLContext {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val sslContext = SSLContext.getInstance("TLSv1.3")
        sslContext.init(null, trustAll, SecureRandom())
        return sslContext
    }

    fun configureAlpn(socket: SSLSocket) {
        val params = socket.sslParameters
        params.applicationProtocols = arrayOf(TailsferProtocol.ALPN)
        socket.sslParameters = params
    }

    fun configureAlpn(serverSocket: SSLServerSocket) {
        val params = serverSocket.sslParameters
        params.applicationProtocols = arrayOf(TailsferProtocol.ALPN)
        serverSocket.sslParameters = params
    }

    private fun generateSelfSignedX509(
        subjectPublicKeyInfoDer: ByteArray,
        privateKey: PrivateKey
    ): X509Certificate {
        // ECDSA with SHA-256 OID: 1.2.840.10045.4.3.2
        val sigAlg = derSequence(
            derOid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x04, 0x03, 0x02))
        )
        // CN=tailsfer.local
        val cnAttr = derSequence(
            derOid(byteArrayOf(0x55, 0x04, 0x03)),
            derUtf8String("tailsfer.local")
        )
        val rdnName = derSequence(derSet(cnAttr))

        val now = System.currentTimeMillis()
        val validity = derSequence(
            derUtcTime(Date(now - 3600_000L)),
            derUtcTime(Date(now + 365L * 24 * 3600_000L))
        )

        val serialBytes = ByteArray(8).also { SecureRandom().nextBytes(it) }
        serialBytes[0] = (serialBytes[0].toInt() and 0x7F).toByte()
        if (serialBytes[0].toInt() == 0) serialBytes[0] = 1

        val tbsCert = derSequence(
            derExplicitTag(0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(BigInteger(1, serialBytes)),
            sigAlg,
            rdnName,
            validity,
            rdnName,
            subjectPublicKeyInfoDer
        )

        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(tbsCert)
        val sigBytes = signer.sign()

        val certDer = derSequence(
            tbsCert,
            sigAlg,
            derBitString(sigBytes)
        )

        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
    }

    private fun derLength(len: Int): ByteArray = when {
        len < 128 -> byteArrayOf(len.toByte())
        len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
        else -> byteArrayOf(0x82.toByte(), (len ushr 8).toByte(), len.toByte())
    }

    private fun derWrap(tag: Int, content: ByteArray): ByteArray {
        val lenBytes = derLength(content.size)
        val out = ByteArrayOutputStream(1 + lenBytes.size + content.size)
        out.write(tag)
        out.write(lenBytes)
        out.write(content)
        return out.toByteArray()
    }

    private fun derSequence(vararg items: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        items.forEach { body.write(it) }
        return derWrap(0x30, body.toByteArray())
    }

    private fun derSet(vararg items: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        items.forEach { body.write(it) }
        return derWrap(0x31, body.toByteArray())
    }

    private fun derExplicitTag(tagNumber: Int, content: ByteArray): ByteArray =
        derWrap(0xA0 or tagNumber, content)

    private fun derInteger(value: BigInteger): ByteArray =
        derWrap(0x02, value.toByteArray())

    private fun derOid(encodedOidBytes: ByteArray): ByteArray =
        derWrap(0x06, encodedOidBytes)

    private fun derUtf8String(text: String): ByteArray =
        derWrap(0x0C, text.toByteArray(Charsets.UTF_8))

    private fun derUtcTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derWrap(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        return derWrap(0x03, content)
    }
}
