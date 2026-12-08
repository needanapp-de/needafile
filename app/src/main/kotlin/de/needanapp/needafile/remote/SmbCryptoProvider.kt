package de.needanapp.needafile.remote

import com.hierynomus.security.AEADBlockCipher
import com.hierynomus.security.Cipher.CryptMode
import com.hierynomus.security.Mac
import com.hierynomus.security.SecurityException
import com.hierynomus.security.SecurityProvider
import com.hierynomus.security.bc.BCSecurityProvider
import java.security.GeneralSecurityException
import java.security.Provider
import java.security.Security
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SMBJ's crypto for the work that goes over every byte: SMB 3 encryption with AES-GCM and the signatures, by Android's
 * own provider, which uses the processor's AES instructions. On Android SMBJ takes BouncyCastle in plain Java for all
 * of it, and that held copies to an encrypting NAS back well below what the network carries. What Android's provider
 * lacks (AES-CCM of SMB 3.0, the logon and key derivation) stays with BouncyCastle.
 */
internal class SmbCryptoProvider : SecurityProvider {
    private val bc = BCSecurityProvider()

    override fun getDigest(name: String) = bc.getDigest(name)

    override fun getCipher(name: String) = bc.getCipher(name)

    override fun getDerivationFunction(name: String) = bc.getDerivationFunction(name)

    override fun getAEADBlockCipher(name: String): AEADBlockCipher {
        val provider = platform
        return if (name == AES_GCM && provider != null && hasGcm) PlatformAead(provider) else bc.getAEADBlockCipher(name)
    }

    override fun getMac(name: String): Mac {
        val provider = platform
        val mac = PLATFORM_MACS[name.uppercase()]
        return if (provider != null && mac != null && mac.jceName in platformMacs) PlatformMac(provider, mac) else bc.getMac(name)
    }

    /** A MAC as SMBJ names it ([PLATFORM_MACS] key), as Android's provider names it, and its kind of key. */
    private class MacName(val jceName: String, val keyAlgorithm: String)

    private class PlatformAead(provider: Provider) : AEADBlockCipher {
        private val cipher = wrap { Cipher.getInstance(AES_GCM, provider) }

        override fun init(mode: CryptMode, key: ByteArray, spec: GCMParameterSpec) = wrap {
            cipher.init(if (mode == CryptMode.ENCRYPT) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), spec)
        }

        override fun updateAAD(bytes: ByteArray, offset: Int, length: Int) = wrap { cipher.updateAAD(bytes, offset, length) }

        // Android's provider holds back everything until doFinal, SMBJ expects an empty part then rather than null
        override fun update(bytes: ByteArray, offset: Int, length: Int): ByteArray = wrap { cipher.update(bytes, offset, length) ?: ByteArray(0) }

        override fun doFinal(bytes: ByteArray, offset: Int, length: Int): ByteArray = wrap { cipher.doFinal(bytes, offset, length) ?: ByteArray(0) }

        // every use starts with init, which resets
        override fun reset() = Unit
    }

    private class PlatformMac(provider: Provider, private val name: MacName) : Mac {
        private val mac = wrap { javax.crypto.Mac.getInstance(name.jceName, provider) }

        override fun init(key: ByteArray) = wrap { mac.init(SecretKeySpec(key, name.keyAlgorithm)) }

        override fun update(b: Byte) = mac.update(b)

        override fun update(bytes: ByteArray) = mac.update(bytes)

        override fun update(bytes: ByteArray, offset: Int, length: Int) = mac.update(bytes, offset, length)

        override fun doFinal(): ByteArray = mac.doFinal()

        override fun reset() = mac.reset()
    }

    companion object {
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val PLATFORM_PROVIDER = "AndroidOpenSSL"

        private val PLATFORM_MACS = mapOf(
            "HMACSHA256" to MacName("HmacSHA256", "HmacSHA256"),
            "AESCMAC" to MacName("AESCMAC", "AES"),
        )

        /** Android's own provider (Conscrypt), null where a device somehow has none. */
        private val platform: Provider? by lazy { Security.getProvider(PLATFORM_PROVIDER) }

        private val hasGcm by lazy { platform?.let { runCatching { Cipher.getInstance(AES_GCM, it) }.isSuccess } == true }

        /** Which of [PLATFORM_MACS] Android's provider has; AES-CMAC not on every Android version. */
        private val platformMacs: Set<String> by lazy {
            val provider = platform ?: return@lazy emptySet()
            PLATFORM_MACS.values.map { it.jceName }.filterTo(HashSet()) { runCatching { javax.crypto.Mac.getInstance(it, provider) }.isSuccess }
        }
    }
}

/** SMBJ wants its own exception for crypto failures. */
private inline fun <T> wrap(block: () -> T): T = try {
    block()
} catch (e: GeneralSecurityException) {
    throw SecurityException(e)
}
