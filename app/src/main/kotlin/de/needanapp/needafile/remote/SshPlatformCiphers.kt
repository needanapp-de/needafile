package de.needanapp.needafile.remote

import com.hierynomus.sshj.transport.cipher.GcmCipher
import net.schmizz.sshj.Config
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.transport.cipher.Cipher
import java.security.Provider
import java.security.Security

/**
 * AES-GCM for SSH by Android's own provider, which uses the processor's AES instructions. sshj asks the servers for
 * ChaCha20 first and computes every cipher with BouncyCastle in plain Java, which held SFTP copies back on phones.
 * Offered first, servers that know AES-GCM (OpenSSH since 6.2) take it; the others go on with sshj's own list.
 */
internal object SshPlatformCiphers {
    private const val PLATFORM_PROVIDER = "AndroidOpenSSL"
    private const val AES_GCM = "AES/GCM/NoPadding"

    private val platform: Provider? by lazy {
        Security.getProvider(PLATFORM_PROVIDER)?.takeIf { runCatching { javax.crypto.Cipher.getInstance(AES_GCM, it) }.isSuccess }
    }

    /** Puts AES-GCM by Android's provider at the head of [config]'s ciphers, where Android has one. */
    fun preferIn(config: Config) {
        val provider = platform ?: return
        val own = listOf(Gcm(provider, "aes128-gcm@openssh.com", 16), Gcm(provider, "aes256-gcm@openssh.com", 32))
        val names = own.map { it.name }.toSet()
        config.cipherFactories = own + config.cipherFactories.filterNot { it.name in names }
    }

    private class Gcm(private val provider: Provider, private val name: String, private val keyBytes: Int) : Factory.Named<Cipher> {
        override fun getName() = name

        override fun create(): Cipher = PlatformGcmCipher(provider, keyBytes)
    }

    /**
     * sshj's AES-GCM with the computing done by [provider]: sshj sets up keys and nonces as ever, only the cipher it
     * hands them to is Android's. Every packet starts it anew with the next nonce.
     */
    private class PlatformGcmCipher(private val provider: Provider, keyBytes: Int) : GcmCipher(IV_BYTES, TAG_BYTES, keyBytes, "AES", AES_GCM) {
        override fun init(mode: Cipher.Mode, key: ByteArray, iv: ByteArray) {
            super.init(mode, key, iv)
            cipher = javax.crypto.Cipher.getInstance(AES_GCM, provider)
            // the next packet initialises the new cipher with the key and nonce sshj just prepared
            initialized = false
        }
    }

    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
}
