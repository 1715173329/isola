package io.github.nongfsq.isola.root

import android.content.res.AssetManager
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Installs the APK's copy of `sirm.sh` where only root can write, and checks it before
 * every run (ADR-0002 decision 2). Root side only.
 *
 * The directory is [DIR], inside Isola's own data dir (sirm-contract §1, mode 700,
 * root-only). Its name is not part of the contract. The copy is checked against the
 * sha256 fixed at build time ([BundledSirm.SHA256]) before each run, and rewritten
 * (temp file, then rename) when it is missing or differs.
 */
internal class ScriptInstaller(
    private val assets: AssetManager,
    private val dir: File = File(DIR),
) {
    private val target = File(dir, "sirm.sh")

    @Volatile private var bundled: ByteArray? = null

    /** The path of a verified copy. Throws [IOException] when it can't be installed. */
    @Synchronized
    fun verifiedPath(): String {
        if (!matches()) install(bundledBytes())
        if (!matches()) throw IOException("$target does not match the APK")
        return target.path
    }

    private fun matches(): Boolean = target.isFile && sha256(target.readBytes()) == BundledSirm.SHA256

    private fun install(bytes: ByteArray) {
        val parent = dir.parentFile
        val newParent = parent != null && !parent.isDirectory
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        // Isola's data dir is mode 700 (sirm.sh sets it again on every write).
        if (newParent) chmod(parent, DIR_MODE)
        chmod(dir, DIR_MODE)
        val temp = File(dir, ".sirm.sh.tmp")
        temp.writeBytes(bytes)
        chmod(temp, FILE_MODE)
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("cannot install $target")
        }
    }

    private fun bundledBytes(): ByteArray =
        bundled ?: assets.open(BundledSirm.ASSET).use { it.readBytes() }.also {
            if (sha256(it) != BundledSirm.SHA256) throw IOException("the bundled sirm.sh does not match its build hash")
            bundled = it
        }

    private fun chmod(
        file: File,
        mode: Int,
    ) {
        try {
            Os.chmod(file.path, mode)
        } catch (e: ErrnoException) {
            throw IOException("chmod ${file.path}: ${e.message}", e)
        }
    }

    companion object {
        const val DIR: String = "/data/adb/storage_isolation_rule_manager/app"
        private const val DIR_MODE = 448 // 0700
        private const val FILE_MODE = 384 // 0600: run as `sh <file>`, never executed directly

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}
