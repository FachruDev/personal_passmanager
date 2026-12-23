package id.fch.brankas

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Fingerprint (or strong face) unlock. The vault key is encrypted with a key that lives in the
 * phone's secure hardware and only works right after a successful scan. Adding a new fingerprint
 * to the phone destroys that key, so someone who enrolls their own finger gets nothing.
 */
object Biometric {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "vault-key-wrapper"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    enum class Problem { CANCELLED, INVALIDATED, FAILED }

    private var active: CancellationSignal? = null

    /** Android draws the prompt itself and would leave it on screen after our own screen is gone. */
    fun cancel() {
        active?.cancel()
        active = null
    }

    private fun file(context: Context) = File(context.filesDir, "fingerprint.key")

    fun isEnabled(context: Context) = file(context).exists()

    fun isAvailable(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 30 -> context.getSystemService(BiometricManager::class.java)
            ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        Build.VERSION.SDK_INT == 29 -> @Suppress("DEPRECATION") (
            context.getSystemService(BiometricManager::class.java)?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
            )
        else -> context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
    }

    fun disable(context: Context) {
        file(context).delete()
        runCatching { KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(ALIAS) }
    }

    /** Takes ownership of [vaultKey] and wipes it. */
    fun enable(activity: Activity, vaultKey: ByteArray, done: (Problem?) -> Unit) {
        val cipher = try {
            disable(activity)
            Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, newKey()) }
        } catch (e: GeneralSecurityException) {
            vaultKey.fill(0)
            return done(Problem.FAILED)
        }
        prompt(activity, "Aktifkan sidik jari", "Batal", cipher) { ready, problem ->
            val result = if (ready == null) problem else runCatching {
                val wrapped = ready.doFinal(vaultKey)
                file(activity).writeBytes(byteArrayOf(ready.iv.size.toByte()) + ready.iv + wrapped)
            }.fold({ null }, { Problem.FAILED })
            vaultKey.fill(0)
            done(result)
        }
    }

    fun unlock(activity: Activity, title: String, done: (ByteArray?, Problem?) -> Unit) {
        val stored = runCatching { file(activity).readBytes() }.getOrNull() ?: return done(null, Problem.FAILED)
        val cipher = try {
            val key = KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as SecretKey?
                ?: throw KeyPermanentlyInvalidatedException()
            Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, stored, 1, stored[0].toInt()))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            disable(activity)
            return done(null, Problem.INVALIDATED)
        } catch (e: GeneralSecurityException) {
            return done(null, Problem.FAILED)
        }
        prompt(activity, title, "Pakai master password", cipher) { ready, problem ->
            if (ready == null) {
                done(null, problem)
            } else {
                val offset = 1 + stored[0]
                val key = runCatching { ready.doFinal(stored, offset, stored.size - offset) }.getOrNull()
                done(key, if (key == null) Problem.FAILED else null)
            }
        }
    }

    private fun newKey(): SecretKey {
        fun generate(strongBox: Boolean): SecretKey {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .setIsStrongBoxBacked(strongBox)
                .build()
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
                init(spec)
                generateKey()
            }
        }
        // StrongBox is a separate security chip. Phones without one use the processor's secure area.
        return try {
            generate(strongBox = true)
        } catch (e: Exception) {
            try {
                generate(strongBox = false)
            } catch (e: IllegalStateException) {
                throw GeneralSecurityException("No fingerprint enrolled", e)
            }
        }
    }

    private fun prompt(
        activity: Activity, title: String, negative: String, cipher: Cipher, done: (Cipher?, Problem?) -> Unit,
    ) {
        val executor = activity.mainExecutor
        val cancel = CancellationSignal().also { active = it }
        BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setNegativeButton(negative, executor) { _, _ -> done(null, Problem.CANCELLED) }
            .build()
            .authenticate(
                BiometricPrompt.CryptoObject(cipher), cancel, executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) =
                        done(result.cryptoObject.cipher, null)

                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        val cancelled = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                            code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        done(null, if (cancelled) Problem.CANCELLED else Problem.FAILED)
                    }
                },
            )
    }
}
