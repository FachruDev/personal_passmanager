package id.fch.brankas.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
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

/**
 * What the vault key encrypts. [recoveryPublic] is what new vault keys are sealed to. Files of
 * version 1 have [recoveryKey] instead, the secret that opens the recovery slot.
 */
@Serializable
internal class Payload(val data: VaultData, val recoveryPublic: String? = null, val recoveryKey: String? = null)

/**
 * An open vault. File layout (big endian):
 *
 *   preamble   "BRNK" | version 2 | memoryKiB 4 | iterations 4 | parallelism 4      17 bytes
 *   password   salt 16 | nonce 12 | wrapped vault key 48                            76 bytes
 *   recovery   salt 16 | one-time public key 32 | nonce 12 | wrapped vault key 48  108 bytes
 *   items      nonce 12 | ciphertext
 *
 * The items are encrypted with a random vault key. That key is stored twice: wrapped under
 * Argon2id(master password), and sealed to an X25519 key pair that comes from Argon2id(recovery
 * key). So either one opens the vault. Everything uses AES-256-GCM and authenticates what precedes it.
 *
 * Only the public half of that pair travels inside the encrypted items. It lets a password change
 * pick a new vault key while the recovery parts already stored elsewhere keep working, and it does
 * not help someone who opens an old backup with an old password to open newer files.
 *
 * Version 1 had no one-time key: its recovery slot was wrapped directly under Argon2id(recovery key),
 * and that secret sat inside the items. Such files still open. [upgrade] turns them into version 2.
 */
class UnlockedVault internal constructor(
    private val header: ByteArray,
    private val key: ByteArray,
    private val recoveryPublic: ByteArray,
    /** Present only while the vault is still version 1. */
    private val oldRecoveryKey: ByteArray?,
    val data: VaultData,
) {
    /** True for a version 1 file, which should be replaced as soon as the password is known. */
    val outdated: Boolean get() = oldRecoveryKey != null

    fun with(data: VaultData) = UnlockedVault(header, key, recoveryPublic, oldRecoveryKey, data)

    /** The same vault with its own copy of the keys, so it can still be saved after this one is wiped. */
    fun detached() = UnlockedVault(header, key.copyOf(), recoveryPublic, oldRecoveryKey?.copyOf(), data)

    fun encrypt(): ByteArray {
        val base64 = Base64.getEncoder()
        val payload = if (oldRecoveryKey != null) Payload(data, recoveryKey = base64.encodeToString(oldRecoveryKey))
        else Payload(data, recoveryPublic = base64.encodeToString(recoveryPublic))
        val plain = VaultCrypto.json.encodeToString(Payload.serializer(), payload).toByteArray()
        try {
            val nonce = VaultCrypto.randomBytes(VaultCrypto.NONCE)
            return header + nonce + VaultCrypto.gcm(Cipher.ENCRYPT_MODE, key, nonce, header, plain)
        } finally {
            plain.fill(0)
        }
    }

    /** Same contents, new vault key and new password. The recovery parts stay valid. */
    fun changePassword(password: String): UnlockedVault = rebuild(password, VaultCrypto.randomBytes(VaultCrypto.KEY))

    /** Same contents, password and vault key in the current file version. */
    fun upgrade(password: String): UnlockedVault {
        VaultCrypto.unwrap(header, VaultCrypto.bytes(password)).fill(0)
        return rebuild(password, key.copyOf())
    }

    private fun rebuild(password: String, newKey: ByteArray): UnlockedVault {
        val recoverySalt = VaultCrypto.slot(header, Slot.RECOVERY).copyOf(VaultCrypto.SALT)
        val newHeader = VaultCrypto.header(VaultCrypto.kdf(header), password, recoverySalt, recoveryPublic, newKey)
        return UnlockedVault(newHeader, newKey, recoveryPublic, null, data)
    }

    /** Same contents and password, new recovery key. The old parts no longer open files saved from now on. */
    fun changeRecovery(password: String, recovery: ByteArray): UnlockedVault {
        VaultCrypto.unwrap(header, VaultCrypto.bytes(password)).fill(0)
        return VaultCrypto.create(password, recovery, data, VaultCrypto.kdf(header))
    }

    fun passwordIs(password: String): Boolean = try {
        VaultCrypto.unwrap(header, VaultCrypto.bytes(password)).fill(0)
        true
    } catch (e: WrongPasswordException) {
        false
    }

    /** Copy of the vault key, for wrapping with a hardware key. The caller must wipe it. */
    fun copyKey(): ByteArray = key.copyOf()

    /** Overwrites the keys in memory. The vault cannot be used afterwards. */
    fun wipe() {
        key.fill(0)
        oldRecoveryKey?.fill(0)
    }
}

enum class Slot { PASSWORD, RECOVERY }

object VaultCrypto {
    internal const val NONCE = 12
    internal const val KEY = 32
    internal const val SALT = 16
    internal const val PREAMBLE = 4 + 1 + 12
    private const val TAG = 16
    private const val WRAPPED = NONCE + KEY + TAG
    private const val PASSWORD_SLOT = SALT + WRAPPED
    private const val OLD_VERSION: Byte = 1
    private const val VERSION: Byte = 2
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
        val key = randomBytes(KEY)
        val recoverySalt = randomBytes(SALT)
        val stretched = derive(recovery, recoverySalt, kdf)
        val recoveryPublic = recoveryPair(stretched).generatePublicKey().encoded
        stretched.fill(0)
        return UnlockedVault(header(kdf, password, recoverySalt, recoveryPublic, key), key, recoveryPublic, null, data)
    }

    internal fun header(
        kdf: KdfParams, password: String, recoverySalt: ByteArray, recoveryPublic: ByteArray, key: ByteArray,
    ): ByteArray {
        val preamble = ByteBuffer.allocate(PREAMBLE)
            .put(MAGIC).put(VERSION)
            .putInt(kdf.memoryKiB).putInt(kdf.iterations).putInt(kdf.parallelism)
            .array()
        val salt = randomBytes(SALT)
        val wrappingKey = derive(bytes(password), salt, kdf)
        val sender = X25519PrivateKeyParameters(random)
        val sealingKey = sealingKey(sender, X25519PublicKeyParameters(recoveryPublic), sender.generatePublicKey(), recoveryPublic)
        try {
            return preamble +
                salt + wrap(wrappingKey, slotAad(preamble, Slot.PASSWORD, salt), key) +
                recoverySalt + sender.generatePublicKey().encoded +
                wrap(sealingKey, slotAad(preamble, Slot.RECOVERY, recoverySalt), key)
        } finally {
            wrappingKey.fill(0)
            sealingKey.fill(0)
        }
    }

    fun open(file: ByteArray, password: String): UnlockedVault =
        openWithKey(file, unwrap(readHeader(file), bytes(password)))

    fun openWithRecovery(file: ByteArray, recovery: ByteArray): UnlockedVault =
        openWithKey(file, unwrapWithRecovery(readHeader(file), recovery))

    /** Opens the vault with a vault key from the hardware keystore. Takes ownership of [key]. */
    fun openWithKey(file: ByteArray, key: ByteArray): UnlockedVault {
        val header = readHeader(file)
        val plain = try {
            gcm(
                Cipher.DECRYPT_MODE, key,
                file.copyOfRange(header.size, header.size + NONCE), header,
                file.copyOfRange(header.size + NONCE, file.size),
            )
        } catch (e: GeneralSecurityException) {
            key.fill(0)
            throw CorruptVaultException("Vault contents failed authentication", e)
        }
        try {
            val payload = json.decodeFromString(Payload.serializer(), plain.decodeToString())
            // The version is authenticated, so a file cannot be passed off as an older one.
            if (header[4] == VERSION) {
                val public = Base64.getDecoder().decode(requireNotNull(payload.recoveryPublic))
                return UnlockedVault(header, key, public, null, payload.data)
            }
            val old = Base64.getDecoder().decode(requireNotNull(payload.recoveryKey))
            return UnlockedVault(header, key, recoveryPair(old).generatePublicKey().encoded, old, payload.data)
        } catch (e: IllegalArgumentException) {
            key.fill(0)
            // The cause may quote decrypted text, so it is deliberately not attached.
            throw CorruptVaultException("Vault contents are not readable")
        } finally {
            plain.fill(0)
        }
    }

    private fun readHeader(file: ByteArray): ByteArray {
        if (file.size < PREAMBLE || !file.copyOf(4).contentEquals(MAGIC)) {
            throw CorruptVaultException("Not a Brankas vault file")
        }
        val size = PREAMBLE + PASSWORD_SLOT + when (file[4]) {
            VERSION -> SALT + KEY + WRAPPED
            OLD_VERSION -> SALT + WRAPPED
            else -> throw CorruptVaultException("Unsupported vault version ${file[4]}")
        }
        if (file.size < size + NONCE + TAG) throw CorruptVaultException("Vault file is cut short")
        return file.copyOf(size)
    }

    internal fun kdf(header: ByteArray): KdfParams {
        val buffer = ByteBuffer.wrap(header, 5, 12)
        return try {
            KdfParams(buffer.int, buffer.int, buffer.int)
        } catch (e: IllegalArgumentException) {
            throw CorruptVaultException("Vault header is damaged", e)
        }
    }

    internal fun slot(header: ByteArray, slot: Slot): ByteArray = when (slot) {
        Slot.PASSWORD -> header.copyOfRange(PREAMBLE, PREAMBLE + PASSWORD_SLOT)
        Slot.RECOVERY -> header.copyOfRange(PREAMBLE + PASSWORD_SLOT, header.size)
    }

    private fun wrap(wrappingKey: ByteArray, aad: ByteArray, key: ByteArray): ByteArray {
        val nonce = randomBytes(NONCE)
        return nonce + gcm(Cipher.ENCRYPT_MODE, wrappingKey, nonce, aad, key)
    }

    /** Takes ownership of [wrappingKey] and wipes it. */
    private fun unwrap(wrappingKey: ByteArray, aad: ByteArray, wrapped: ByteArray): ByteArray = try {
        gcm(Cipher.DECRYPT_MODE, wrappingKey, wrapped.copyOf(NONCE), aad, wrapped.copyOfRange(NONCE, WRAPPED))
    } catch (e: GeneralSecurityException) {
        throw WrongPasswordException()
    } finally {
        wrappingKey.fill(0)
    }

    /** The vault key from the password slot. */
    internal fun unwrap(header: ByteArray, password: ByteArray): ByteArray {
        val slot = slot(header, Slot.PASSWORD)
        val salt = slot.copyOf(SALT)
        val aad = slotAad(header.copyOf(PREAMBLE), Slot.PASSWORD, salt)
        return unwrap(derive(password, salt, kdf(header)), aad, slot.copyOfRange(SALT, slot.size))
    }

    private fun unwrapWithRecovery(header: ByteArray, recovery: ByteArray): ByteArray {
        val slot = slot(header, Slot.RECOVERY)
        val salt = slot.copyOf(SALT)
        val aad = slotAad(header.copyOf(PREAMBLE), Slot.RECOVERY, salt)
        val stretched = derive(recovery, salt, kdf(header))
        if (header[4] == OLD_VERSION) return unwrap(stretched, aad, slot.copyOfRange(SALT, slot.size))
        val pair = recoveryPair(stretched)
        stretched.fill(0)
        val sender = X25519PublicKeyParameters(slot, SALT)
        val sealingKey = try {
            sealingKey(pair, sender, sender, pair.generatePublicKey().encoded)
        } catch (e: IllegalStateException) {
            throw WrongPasswordException() // A damaged one-time key without a usable shared secret.
        }
        return unwrap(sealingKey, aad, slot.copyOfRange(SALT + KEY, slot.size))
    }

    private fun recoveryPair(stretched: ByteArray): X25519PrivateKeyParameters {
        val seed = hkdf(stretched, "brankas recovery key pair".toByteArray())
        return X25519PrivateKeyParameters(seed).also { seed.fill(0) }
    }

    private fun sealingKey(
        mine: X25519PrivateKeyParameters, theirs: X25519PublicKeyParameters,
        sender: X25519PublicKeyParameters, recipient: ByteArray,
    ): ByteArray {
        val shared = ByteArray(KEY)
        X25519Agreement().run { init(mine); calculateAgreement(theirs, shared, 0) }
        return hkdf(shared, "brankas recovery slot".toByteArray() + sender.encoded + recipient).also { shared.fill(0) }
    }

    private fun hkdf(secret: ByteArray, info: ByteArray): ByteArray = ByteArray(KEY).also {
        HKDFBytesGenerator(SHA256Digest()).run { init(HKDFParameters(secret, null, info)); generateBytes(it, 0, KEY) }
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
