package id.fch.brankas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import id.fch.brankas.core.CorruptVaultException
import id.fch.brankas.core.Strength
import id.fch.brankas.core.UnlockedVault
import id.fch.brankas.core.VaultCrypto
import id.fch.brankas.core.VaultData
import id.fch.brankas.core.VaultStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The vault while the app runs. Everything here is called on the main thread; key derivation and
 * file writes move to background threads by themselves.
 */
class Session(directory: File) {
    private val storage = VaultStorage(directory)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val writing = Mutex()
    private var busy = 0
    private var lockWhenDone = false
    private var replacing = false
    private var saving: Job? = null

    var vault by mutableStateOf<UnlockedVault?>(null)
        private set
    var exists by mutableStateOf(storage.exists)
        private set

    /** Set after a recovery: the person does not know the master password, so they must pick a new one. */
    var needsNewPassword by mutableStateOf(false)
        private set

    /** True when the typed master password would fall quickly to someone who has a copy of the file. */
    var weakPassword by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set

    val data: VaultData get() = vault?.data ?: VaultData()

    suspend fun create(password: String, recovery: ByteArray) = critical {
        val fresh = withContext(Dispatchers.Default) { VaultCrypto.create(password, recovery) }
        write(fresh.encrypt(), forgetPrevious = true)
        exists = true
        vault = fresh
    }

    suspend fun unlock(password: String) = open(password) { VaultCrypto.open(it, password) }

    suspend fun unlockWithRecovery(recovery: ByteArray) {
        open { VaultCrypto.openWithRecovery(it, recovery) }
        needsNewPassword = true
    }

    suspend fun unlockWithKey(key: ByteArray, thenNewPassword: Boolean = false) {
        // Opening wipes the key when it fails, and the previous file may still need it.
        try {
            open { VaultCrypto.openWithKey(it, key.copyOf()) }
        } finally {
            key.fill(0)
        }
        if (thenNewPassword) needsNewPassword = true
    }

    private suspend fun open(password: String? = null, read: (ByteArray) -> UnlockedVault) = critical {
        val found = withContext(Dispatchers.Default) { writing.withLock { storage.open(read) } }
        // A vault from version 1.0 of the app is rewritten, before anything can be edited in it.
        val opened = if (password != null && found.outdated) {
            withContext(Dispatchers.Default) { found.upgrade(password).also { found.wipe() } }.also {
                try {
                    write(it.encrypt(), forgetPrevious = true)
                } catch (e: IOException) {
                    // The old file is intact and still opens. The next save tries again.
                }
            }
        } else found
        vault = opened
        if (password != null) judge(password)
        val now = System.currentTimeMillis()
        if (opened.data.purgeTrash(now) != opened.data) update { purgeTrash(now) }
    }

    /** Reads a backup file without touching the current vault. */
    suspend fun readBackup(bytes: ByteArray, password: String?, recovery: ByteArray?): VaultData =
        withContext(Dispatchers.Default) { openBackup(bytes, password, recovery).run { wipe(); data } }

    /** First start on a new phone: the backup becomes the vault. */
    suspend fun adoptBackup(bytes: ByteArray, password: String?, recovery: ByteArray?) = critical {
        check(!storage.exists)
        val opened = withContext(Dispatchers.Default) {
            openBackup(bytes, password, recovery).let { if (it.outdated && password != null) it.upgrade(password) else it }
        }
        write(opened.encrypt(), forgetPrevious = true)
        exists = true
        vault = opened
        needsNewPassword = password == null
        if (password != null) judge(password)
    }

    private suspend fun judge(password: String) {
        weakPassword = withContext(Dispatchers.Default) { !Strength.goodMaster(password) }
    }

    private fun openBackup(bytes: ByteArray, password: String?, recovery: ByteArray?): UnlockedVault =
        if (password != null) VaultCrypto.open(bytes, password)
        else VaultCrypto.openWithRecovery(bytes, requireNotNull(recovery))

    /** Changes the contents and saves them. */
    fun update(change: VaultData.(now: Long) -> VaultData) {
        // Nothing may be saved with the old key while the key is being replaced.
        if (replacing) return
        val current = vault ?: return
        val next = current.with(current.data.change(System.currentTimeMillis()))
        vault = next
        // Encrypting files takes a moment. A copy of the key means locking never has to wait for it.
        val snapshot = next.detached()
        // Undispatched, so saves queue in the order they were made and before any later key change.
        saving = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            saveFailed = runCatching {
                writing.withLock { withContext(Dispatchers.IO) { storage.write(snapshot.encrypt()) } }
            }.isFailure
            snapshot.wipe()
        }
    }

    /** Waits for the last change to reach the disk. False means it did not. */
    suspend fun saved(): Boolean {
        saving?.join()
        return !saveFailed
    }

    suspend fun changePassword(password: String) {
        replaceVault { it.changePassword(password) }
        weakPassword = false
    }

    suspend fun changeRecovery(password: String, recovery: ByteArray) =
        replaceVault { it.changeRecovery(password, recovery) }

    private suspend fun replaceVault(build: (UnlockedVault) -> UnlockedVault) = critical {
        val old = checkNotNull(vault)
        replacing = true
        try {
            val next = withContext(Dispatchers.Default) { build(old) }
            write(next.encrypt(), forgetPrevious = true)
            vault = next
            old.wipe()
            needsNewPassword = false
        } finally {
            replacing = false
        }
    }

    suspend fun passwordIs(password: String): Boolean {
        val current = vault ?: return false
        val right = critical { withContext(Dispatchers.Default) { current.passwordIs(password) } }
        if (right) judge(password)
        if (right && vault?.outdated == true) {
            try {
                replaceVault { it.upgrade(password) }
            } catch (e: IOException) {
                // Not worth a message: the old file still opens, and the next typed password tries again.
            }
        }
        return right
    }

    suspend fun backupBytes(): ByteArray? = critical { vault?.let { withContext(Dispatchers.Default) { it.encrypt() } } }

    fun lock() {
        if (busy > 0) {
            lockWhenDone = true
            return
        }
        vault?.wipe()
        vault = null
        needsNewPassword = false
    }

    private suspend fun write(bytes: ByteArray, forgetPrevious: Boolean = false) =
        // The lock is taken on the main thread, which keeps saves in the order they were made.
        writing.withLock { withContext(Dispatchers.IO) { storage.write(bytes, forgetPrevious) } }

    /** Locking wipes the keys, so it waits for work that is still using them. */
    private suspend fun <T> critical(block: suspend () -> T): T {
        busy++
        try {
            return block()
        } finally {
            if (--busy == 0 && lockWhenDone) {
                lockWhenDone = false
                lock()
            }
        }
    }
}
