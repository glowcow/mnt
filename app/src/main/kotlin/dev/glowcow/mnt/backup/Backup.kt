package dev.glowcow.mnt.backup

import android.content.Context
import android.net.Uri
import dev.glowcow.mnt.data.AppSettings
import dev.glowcow.mnt.data.Palette
import dev.glowcow.mnt.data.SettingsStore
import dev.glowcow.mnt.data.ThemeMode
import dev.glowcow.mnt.files.Place
import dev.glowcow.mnt.files.SortBy
import dev.glowcow.mnt.net.Connections
import dev.glowcow.mnt.view.code.CodeScheme
import java.io.BufferedInputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class RestoreOutcome { RESTORED, WRONG_PASSWORD, INVALID }

/** Saves the settings, the servers, the pinned folders and the search history to a file the user picks, and reads them back. */
class Backup(private val context: Context, private val settings: SettingsStore, private val connections: Connections) {

    /** Writes a backup to [uri], encrypted when [password] is given; the servers' passwords go only into an encrypted one. */
    suspend fun save(uri: Uri, password: String?): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val current = settings.settings.first()
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("no stream")
            (if (password.isNullOrEmpty()) out else BackupCrypto.encrypt(out, password.toCharArray())).use {
                BackupArchive.write(
                    it,
                    BackupManifest(
                        createdAt = System.currentTimeMillis(),
                        app = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
                        settings = BackupSettings(
                            current.theme.name, current.palette.name, current.appUpdate, current.showHidden, current.sortBy.name, current.sortDescending,
                            current.pinned, current.hiddenPlaces.toList(), current.searches, current.binExternal,
                            current.codeLight.name, current.codeDark.name, current.wrapLines, current.lineNumbers, current.linksInApp, current.pages,
                            current.ultraHdr, current.thumbnails, current.thumbnailsFar, current.photoMap, current.waves, current.video, current.thumbnailsVideo,
                        ),
                        servers = connections.list.value.map { if (password.isNullOrEmpty()) it.copy(password = "") else it },
                    ),
                )
            }
        }.isSuccess
    }

    /** Whether the file at [uri] asks for a password; null when it cannot be read. */
    suspend fun isEncrypted(uri: Uri): Boolean? = withContext(Dispatchers.IO) {
        runCatching { open(uri).use { BackupCrypto.isEncrypted(it.readNBytes(BackupCrypto.MAGIC.size)) } }.getOrNull()
    }

    /**
     * Adds the servers, the pinned folders and the searches of the backup at [uri] to the ones here. With
     * [overwrite] everything here is replaced by what the backup holds, the settings too.
     */
    suspend fun restore(uri: Uri, password: String?, overwrite: Boolean): RestoreOutcome = withContext(Dispatchers.IO) {
        try {
            val manifest = open(uri).use { raw ->
                val input = BufferedInputStream(raw)
                input.mark(BackupCrypto.MAGIC.size)
                val encrypted = BackupCrypto.isEncrypted(input.readNBytes(BackupCrypto.MAGIC.size))
                input.reset()
                if (encrypted && password.isNullOrEmpty()) return@withContext RestoreOutcome.WRONG_PASSWORD
                BackupArchive.read(if (encrypted) BackupCrypto.decrypt(input, password!!.toCharArray()) else input)
            }
            val kept = kept(manifest.settings)
            connections.take(manifest.servers.filter { it.id.isNotBlank() }.distinctBy { it.id }.take(MAX_LIST), overwrite)
            if (overwrite) settings.restore(kept) else settings.add(kept.pinned, kept.searches)
            RestoreOutcome.RESTORED
        } catch (error: WrongPasswordException) {
            RestoreOutcome.WRONG_PASSWORD
        } catch (error: Exception) {
            RestoreOutcome.INVALID
        }
    }

    private fun open(uri: Uri): InputStream = context.contentResolver.openInputStream(uri) ?: error("no stream")

    private companion object {
        const val MAX_LIST = 500
        const val MAX_TEXT = 4_096

        /** What a backup holds as settings of this app: names it does not know give way to the defaults, lists are cut to a sane length. */
        fun kept(saved: BackupSettings): AppSettings {
            val defaults = AppSettings()
            fun List<String>.sane() = filter { it.isNotBlank() && it.length <= MAX_TEXT }.distinct().take(MAX_LIST)
            return AppSettings(
                theme = runCatching { ThemeMode.valueOf(saved.theme) }.getOrDefault(defaults.theme),
                palette = runCatching { Palette.valueOf(saved.palette) }.getOrDefault(defaults.palette),
                appUpdate = saved.appUpdate,
                showHidden = saved.showHidden,
                binExternal = saved.binExternal,
                sortBy = runCatching { SortBy.valueOf(saved.sortBy) }.getOrDefault(defaults.sortBy),
                sortDescending = saved.sortDescending,
                pinned = saved.pinned.sane().filter { it.startsWith('/') },
                hiddenPlaces = saved.hiddenPlaces.filter { name -> Place.entries.any { it.name == name } }.toSet(),
                searches = saved.searches.sane(),
                codeLight = saved.codeLight?.let { runCatching { CodeScheme.valueOf(it) }.getOrNull() } ?: defaults.codeLight,
                codeDark = saved.codeDark?.let { runCatching { CodeScheme.valueOf(it) }.getOrNull() } ?: defaults.codeDark,
                wrapLines = saved.wrapLines,
                lineNumbers = saved.lineNumbers,
                linksInApp = saved.linksInApp,
                pages = saved.pages,
                ultraHdr = saved.ultraHdr,
                thumbnails = saved.thumbnails,
                thumbnailsFar = saved.thumbnailsFar,
                thumbnailsVideo = saved.thumbnailsVideo,
                photoMap = saved.photoMap,
                waves = saved.waves,
                video = saved.video,
            )
        }
    }
}
