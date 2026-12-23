package id.fch.brankas.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class WrongPasswordException : Exception("This secret does not open the vault")
class CorruptVaultException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class KdfParams(val memoryKiB: Int = 64 * 1024, val iterations: Int = 3, val parallelism: Int = 4) {
    init {
        // Bounds stop a tampered file from requesting absurd memory or trivially weak hashing.
        require(memoryKiB in 19 * 1024..512 * 1024) { "KDF memory out of range" }
        require(iterations in 2..20) { "KDF iterations out of range" }
        require(parallelism in 1..8) { "KDF parallelism out of range" }
    }
}

/** What the vault key encrypts: the items, and the key the recovery key derives to (see [UnlockedVault]). */
@Serializable
internal class Payload(val data: VaultData, val recoveryKey: String)

/**
 * An open vault. File layout (big endian):
 *
 *   preamble   "BRNK" | version 1 | memoryKiB 4 | iterations 4 | parallelism 4      17 bytes
 *   password   salt 16 | nonce 12 | wrapped vault key 48                            76 bytes
 *   recovery   salt 16 | nonce 12 | wrapped vault key 48                            76 bytes
 *   items      nonce 12 | ciphertext
 *
 * The items are encrypted with a random vault key. That key is stored twice, wrapped once under
 * Argon2id(master password) and once under Argon2id(recovery key), so either one opens the vault.
 * Everything uses AES-256-GCM and authenticates what precedes it.
 *
 * The recovery wrapping key travels inside the encrypted items. That lets a password change pick a
 * new vault key while the recovery parts already stored elsewhere keep working.
 */
class UnlockedVault internal constructor(
    private val header: ByteArray,
    private val key: ByteArray,
    private val recoveryKey: ByteArray,
    val data: VaultData,
) {
    fun with(data: VaultData) = UnlockedVault(header, key, recoveryKey, data)

    fun encrypt(): ByteArray {
        val payload = Payload(data, Base64.getEncoder().encodeToString(recoveryKey))
        val plain = VaultCrypto.json.encodeToString(Payload.serializer(), payload).toByteArray()
        try {
            val nonce = VaultCrypto.randomBytes(VaultCrypto.NONCE)
            return header + nonce + VaultCrypto.gcm(Cipher.ENCRYPT_MODE, key, nonce, header, plain)
        } finally {
            plain.fill(0)
        }
    }

    /** Same contents, new vault key and new password. The recovery parts stay valid. */
    fun changePassword(password: String): UnlockedVault {
        val preamble = header.copyOf(VaultCrypto.PREAMBLE)
        val newKey = VaultCrypto.randomBytes(VaultCrypto.KEY)
        val recoverySalt = VaultCrypto.slot(header, Slot.RECOVERY).copyOf(VaultCrypto.SALT)
        val newHeader = preamble +
            VaultCrypto.wrap(preamble, Slot.PASSWORD, VaultCrypto.bytes(password), newKey) +
            VaultCrypto.wrapWith(preamble, Slot.RECOVERY, recoverySalt, recoveryKey, newKey)
        return UnlockedVault(newHeader, newKey, recoveryKey.copyOf(), data)
    }

    /** Same contents and password, new recovery key. The old parts no longer open files saved from now on. */
    fun changeRecovery(password: String, recovery: ByteArray): UnlockedVault {
        VaultCrypto.unwrap(header, Slot.PASSWORD, VaultCrypto.bytes(password)).fill(0)
        return VaultCrypto.create(password, recovery, data, VaultCrypto.kdf(header))
    }

    fun passwordIs(password: String): Boolean = try {
        VaultCrypto.unwrap(header, Slot.PASSWORD, VaultCrypto.bytes(password)).fill(0)
        true
    } catch (e: WrongPasswordException) {
        false
    }

    /** Copy of the vault key, for wrapping with a hardware key. The caller must wipe it. */
    fun copyKey(): ByteArray = key.copyOf()

    /** Overwrites the keys in memory. The vault cannot be used afterwards. */
    fun wipe() {
        key.fill(0)
        recoveryKey.fill(0)
    }
}

enum class Slot { PASSWORD, RECOVERY }

object VaultCrypto {
    internal const val NONCE = 12
    internal const val KEY = 32
    internal const val SALT = 16
    internal const val PREAMBLE = 4 + 1 + 12
    private const val TAG = 16
    private const val SLOT = SALT + NONCE + KEY + TAG
    private const val HEADER = PREAMBLE + 2 * SLOT
    private const val VERSION: Byte = 1
    private val MAGIC = "BRNK".toByteArray(Charsets.US_ASCII)
    private val random = SecureRandom()

    internal val json = Json { ignoreUnknownKeys = true }

    /** Makes a vault with a fresh random vault key. */
    fun create(
        password: String,
        recovery: ByteArray,
        data: VaultData = VaultData(),
        kdf: KdfParams = KdfParams(),
    ): UnlockedVault {
        val preamble = ByteBuffer.allocate(PREAMBLE)
            .put(MAGIC).put(VERSION)
            .putInt(kdf.memoryKiB).putInt(kdf.iterations).putInt(kdf.parallelism)
            .array()
        val key = randomBytes(KEY)
        val recoverySalt = randomBytes(SALT)
        val recoveryKey = derive(recovery, recoverySalt, kdf)
        val header = preamble +
            wrap(preamble, Slot.PASSWORD, bytes(password), key) +
            wrapWith(preamble, Slot.RECOVERY, recoverySalt, recoveryKey, key)
        return UnlockedVault(header, key, recoveryKey, data)
    }

    fun open(file: ByteArray, password: String): UnlockedVault =
        openWithKey(file, unwrap(readHeader(file), Slot.PASSWORD, bytes(password)))

    fun openWithRecovery(file: ByteArray, recovery: ByteArray): UnlockedVault =
        openWithKey(file, unwrap(readHeader(file), Slot.RECOVERY, recovery))

    /** Opens the vault with a vault key from the hardware keystore. Takes ownership of [key]. */
    fun openWithKey(file: ByteArray, key: ByteArray): UnlockedVault {
        val header = readHeader(file)
        val plain = try {
            gcm(
                Cipher.DECRYPT_MODE, key,
                file.copyOfRange(HEADER, HEADER + NONCE), header,
                file.copyOfRange(HEADER + NONCE, file.size),
            )
        } catch (e: GeneralSecurityException) {
            key.fill(0)
            throw CorruptVaultException("Vault contents failed authentication", e)
        }
        try {
            val payload = json.decodeFromString(Payload.serializer(), plain.decodeToString())
            return UnlockedVault(header, key, Base64.getDecoder().decode(payload.recoveryKey), payload.data)
        } catch (e: IllegalArgumentException) {
            key.fill(0)
            // The cause may quote decrypted text, so it is deliberately not attached.
            throw CorruptVaultException("Vault contents are not readable")
        } finally {
            plain.fill(0)
        }
    }

    private fun readHeader(file: ByteArray): ByteArray {
        if (file.size < HEADER + NONCE + TAG || !file.copyOf(4).contentEquals(MAGIC)) {
            throw CorruptVaultException("Not a Brankas vault file")
        }
        if (file[4] != VERSION) throw CorruptVaultException("Unsupported vault version ${file[4]}")
        return file.copyOf(HEADER)
    }

    internal fun kdf(header: ByteArray): KdfParams {
        val buffer = ByteBuffer.wrap(header, 5, 12)
        return try {
            KdfParams(buffer.int, buffer.int, buffer.int)
        } catch (e: IllegalArgumentException) {
            throw CorruptVaultException("Vault header is damaged", e)
        }
    }

    internal fun slot(header: ByteArray, slot: Slot): ByteArray {
        val start = PREAMBLE + slot.ordinal * SLOT
        return header.copyOfRange(start, start + SLOT)
    }

    internal fun wrap(preamble: ByteArray, slot: Slot, secret: ByteArray, key: ByteArray): ByteArray {
        val salt = randomBytes(SALT)
        val wrappingKey = derive(secret, salt, kdf(preamble))
        try {
            return wrapWith(preamble, slot, salt, wrappingKey, key)
        } finally {
            wrappingKey.fill(0)
        }
    }

    internal fun wrapWith(
        preamble: ByteArray, slot: Slot, salt: ByteArray, wrappingKey: ByteArray, key: ByteArray,
    ): ByteArray {
        val nonce = randomBytes(NONCE)
        return salt + nonce + gcm(Cipher.ENCRYPT_MODE, wrappingKey, nonce, slotAad(preamble, slot, salt), key)
    }

    internal fun unwrap(header: ByteArray, slot: Slot, secret: ByteArray): ByteArray {
        val bytes = slot(header, slot)
        val salt = bytes.copyOf(SALT)
        val wrappingKey = derive(secret, salt, kdf(header))
        try {
            return gcm(
                Cipher.DECRYPT_MODE, wrappingKey,
                bytes.copyOfRange(SALT, SALT + NONCE),
                slotAad(header.copyOf(PREAMBLE), slot, salt),
                bytes.copyOfRange(SALT + NONCE, SLOT),
            )
        } catch (e: GeneralSecurityException) {
            throw WrongPasswordException()
        } finally {
            wrappingKey.fill(0)
        }
    }

    private fun slotAad(preamble: ByteArray, slot: Slot, salt: ByteArray) =
        preamble + byteArrayOf(slot.ordinal.toByte()) + salt

    /** The same characters can be typed as different code points, depending on the keyboard. */
    internal fun bytes(password: String): ByteArray =
        Normalizer.normalize(password, Normalizer.Form.NFKC).toByteArray()

    private fun derive(secret: ByteArray, salt: ByteArray, kdf: KdfParams): ByteArray {
        val generator = Argon2BytesGenerator()
        generator.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(kdf.memoryKiB)
                .withIterations(kdf.iterations)
                .withParallelism(kdf.parallelism)
                .withSalt(salt)
                .build(),
        )
        return ByteArray(KEY).also { generator.generateBytes(secret, it) }
    }

    internal fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray, input: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG * 8, nonce))
            updateAAD(aad)
            doFinal(input)
        }

    internal fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
}
