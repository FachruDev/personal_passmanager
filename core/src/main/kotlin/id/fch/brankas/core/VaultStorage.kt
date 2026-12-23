package id.fch.brankas.core

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Keeps the encrypted vault on disk, plus the version before the last save in case a file is damaged. */
class VaultStorage(directory: File) {
    private val current = File(directory, "vault.brankas")
    private val previous = File(directory, "vault.previous")
    private val pending = File(directory, "vault.pending")

    val exists: Boolean get() = current.exists() || previous.exists()

    fun read(): ByteArray = (if (current.exists()) current else previous).readBytes()

    /** Runs [open] on the current file and falls back to the previous one only if the current is damaged. */
    fun <T> open(open: (ByteArray) -> T): T = try {
        open(read())
    } catch (e: CorruptVaultException) {
        if (!current.exists() || !previous.exists()) throw e
        open(previous.readBytes())
    }

    /**
     * Replaces the vault. A crash at any point leaves either the old or the new file complete.
     * [forgetPrevious] is used after a password change: the old copy still opens with the old password.
     */
    fun write(bytes: ByteArray, forgetPrevious: Boolean = false) {
        FileOutputStream(pending).use {
            it.write(bytes)
            it.fd.sync()
        }
        if (!forgetPrevious && current.exists()) {
            Files.copy(current.toPath(), previous.toPath(), REPLACE_EXISTING)
        }
        Files.move(pending.toPath(), current.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        if (forgetPrevious) previous.delete()
    }
}
