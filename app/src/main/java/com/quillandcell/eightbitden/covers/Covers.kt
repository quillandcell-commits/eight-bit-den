package com.quillandcell.eightbitden.covers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.net.toUri
import com.quillandcell.eightbitden.data.db.GameDao
import com.quillandcell.eightbitden.data.db.GameEntity
import com.quillandcell.eightbitden.settings.GlobalSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Where a game's picture comes from, best first. */
enum class CoverSource { CUSTOM, LOCAL, DOWNLOADED, PLACEHOLDER }

/** Progress of a cover-art run, for the settings dialog and the library's messages. */
data class CoverStatus(
    val running: Boolean = false,
    val checked: Int = 0,
    val total: Int = 0,
    val found: Int = 0,
    /** Set when a run ends: a short summary for a snackbar ("12 covers downloaded"). */
    val lastSummary: String? = null,
)

/**
 * Cover art for the library, from (best first):
 *  1. the player's own picture: "Set cover…" or an in-game screenshot (games.cover_path)
 *  2. an image next to the game file, or in a "covers" folder, with the same name (games.local_cover_uri)
 *  3. box art downloaded once from libretro-thumbnails and kept in files/covers/net
 *  4. a generated tile (drawn in Compose: never a broken picture)
 * NES and Disk System files carry no artwork of their own, so there is nothing embedded to read.
 *
 * This class is the ONLY code in the app that uses the network. It sends nothing but an HTTPS
 * request for an image whose URL contains the game's name: no account, identifiers, analytics,
 * cookies, or device details (a fixed User-Agent replaces Android's default one).
 */
class Covers(
    private val context: Context,
    private val games: GameDao,
    private val settings: GlobalSettings,
    private val scope: CoroutineScope,
) {
    val netDir = File(context.filesDir, "covers/net")
    val customDir = File(context.filesDir, "covers/custom")

    private val _status = MutableStateFlow(CoverStatus())
    val status: StateFlow<CoverStatus> = _status.asStateFlow()

    /** Bumped whenever a picture appears or disappears, so tiles reload. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val index: CoverIndex by lazy {
        // Packaged as covers/cover_index.tsv (the build unpacks the .gz in the source tree).
        runCatching { CoverIndex.load { context.assets.open("covers/cover_index.tsv") } }
            .recoverCatching { CoverIndex.load { context.assets.open("covers/cover_index.tsv.gz") } }
            .getOrElse { CoverIndex(emptySequence()) }
    }
    private var job: Job? = null
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    // ------------------------------------------------------------------ pictures ----------

    fun systemOf(game: GameEntity): CoverSystem? = when (game.mapMode) {
        "MUSIC" -> null // .nsf music files have no box
        "DISK" -> CoverSystem.FDS
        else -> CoverSystem.NES
    }

    fun netFile(game: GameEntity) = File(netDir, "%08X.png".format(game.crc32 and 0xFFFFFFFFL))
    private fun missFile(game: GameEntity) = File(netDir, "%08X.miss".format(game.crc32 and 0xFFFFFFFFL))

    fun sourceOf(game: GameEntity): CoverSource = when {
        game.coverPath != null && File(game.coverPath).exists() -> CoverSource.CUSTOM
        game.localCoverUri != null -> CoverSource.LOCAL
        netFile(game).exists() -> CoverSource.DOWNLOADED
        else -> CoverSource.PLACEHOLDER
    }

    /** The game's picture, or null for the generated tile. Decoded small and cached. */
    suspend fun picture(game: GameEntity, maxSide: Int = 480): ImageBitmap? = withContext(Dispatchers.IO) {
        val candidates = buildList {
            game.coverPath?.let { add("f:$it") }
            game.localCoverUri?.let { add("u:$it") }
            add("f:${netFile(game).path}")
        }
        for (c in candidates) {
            val key = "$c@$maxSide"
            cache.get(key)?.let { return@withContext it }
            val bmp = runCatching { decode(c, maxSide) }.getOrNull() ?: continue
            return@withContext bmp.asImageBitmap().also { cache.put(key, it) }
        }
        null
    }

    private fun decode(source: String, maxSide: Int): Bitmap? {
        val path = source.substring(2)
        val isFile = source.startsWith("f:")
        if (isFile && !File(path).exists()) return null
        fun open(): java.io.InputStream? =
            if (isFile) File(path).inputStream() else context.contentResolver.openInputStream(path.toUri())
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (open() ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) } // bounds only: returns null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return open()?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    /** "Set cover…": copies (and shrinks) the picked image into the app, replacing any earlier one. */
    suspend fun setCustom(game: GameEntity, image: Uri) = withContext(Dispatchers.IO) {
        val bmp = decode("u:$image", 800) ?: throw IOException("That file isn't a picture this phone can open")
        customDir.mkdirs()
        val file = File(customDir, "${game.id}-${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        game.coverPath?.let { old -> if (old != file.path) File(old).delete() }
        games.setCover(game.id, file.path)
        changed()
    }

    /** "Reset cover": forgets the player's own picture; the next source takes over. */
    suspend fun resetCustom(game: GameEntity) = withContext(Dispatchers.IO) {
        game.coverPath?.let { File(it).delete() }
        games.setCover(game.id, null)
        changed()
    }

    /** "Clear cover cache": deletes every downloaded picture (your own and local ones stay). */
    suspend fun clearCache(): Int = withContext(Dispatchers.IO) {
        job?.cancel()
        val files = netDir.listFiles().orEmpty()
        val pictures = files.count { it.name.endsWith(".png") }
        files.forEach { it.delete() }
        changed()
        pictures
    }

    private fun changed() {
        cache.evictAll()
        _version.update { it + 1 }
    }

    // ------------------------------------------------------------------ downloads ---------

    /** Library changed or the app started: fetch what's missing, on unmetered networks only. */
    fun autoStart() {
        if (!settings.coverDownload || !settings.coverPromptAnswered || !isUnmetered()) return
        start(force = false)
    }

    /** "Refresh covers": tries every game again now (any connection), including earlier misses. */
    fun refresh(): Boolean {
        if (!settings.coverDownload) return false
        if (!isOnline()) {
            _status.update { it.copy(lastSummary = "No internet connection: covers will download later") }
            return false
        }
        start(force = true)
        return true
    }

    fun stop() { job?.cancel() }

    fun clearSummary() = _status.update { it.copy(lastSummary = null) }

    private fun start(force: Boolean) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            val todo = games.allOnce().filter { g ->
                systemOf(g) != null && g.coverPath == null && g.localCoverUri == null && !netFile(g).exists() &&
                    (force || !missFile(g).let { it.exists() && System.currentTimeMillis() - it.lastModified() < RETRY_MISSES_MS })
            }.distinctBy { it.crc32 }
            if (todo.isEmpty()) {
                if (force) _status.value = CoverStatus(lastSummary = "Every game already has a cover")
                return@launch
            }
            _status.value = CoverStatus(running = true, total = todo.size)
            netDir.mkdirs()
            var found = 0
            var stoppedBy: String? = null
            try {
                for ((i, game) in todo.withIndex()) {
                    if (!isActive || !settings.coverDownload) { stoppedBy = "Cover download stopped"; break }
                    val system = systemOf(game) ?: continue
                    when (fetchOne(game, system)) {
                        Fetch.FOUND -> { found++; changed() }
                        Fetch.MISSING -> missFile(game).writeText("")
                        Fetch.OFFLINE -> { stoppedBy = "Lost the connection: the rest will download later"; break }
                    }
                    _status.update { it.copy(checked = i + 1, found = found) }
                    delay(150) // gentle on GitHub and the battery
                }
            } catch (e: CancellationException) {
                stoppedBy = "Cover download stopped"
            } catch (e: Exception) {
                // Never let cover art take the app down: report it and try again next time.
                stoppedBy = "Couldn't download covers right now"
            } finally {
                val summary = stoppedBy ?: when (found) {
                    0 -> if (force) "No new covers found (games without one keep their tile)" else null
                    1 -> "1 cover downloaded"
                    else -> "$found covers downloaded"
                }
                _status.value = CoverStatus(lastSummary = summary)
            }
        }
    }

    private enum class Fetch { FOUND, MISSING, OFFLINE }

    private fun fetchOne(game: GameEntity, system: CoverSystem): Fetch {
        for (name in index.candidates(system, game.crc32, game.fileName)) {
            val bytes = try {
                download(CoverIndex.urlFor(system, name))
            } catch (e: IOException) {
                return Fetch.OFFLINE
            } ?: continue
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val scaled = if (maxOf(bmp.width, bmp.height) > 640) {
                val s = 640f / maxOf(bmp.width, bmp.height)
                Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true)
            } else bmp
            val tmp = File(netDir, netFile(game).name + ".tmp")
            FileOutputStream(tmp).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(netFile(game))
            return Fetch.FOUND
        }
        return Fetch.MISSING
    }

    /** One HTTPS GET of a libretro-thumbnails image. Null = not there (404). */
    private fun download(url: String): ByteArray? {
        require(CoverIndex.isAllowedUrl(url)) { "Covers only come from libretro-thumbnails" }
        val conn = URL(url).openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "8-Bit-Den-covers") // no device model or Android version
            conn.setRequestProperty("Accept", "image/png")
            return when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_OK -> conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) return null
                    }
                    out.toByteArray()
                }
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> if (code >= 500 || code == 429) throw IOException("Server busy ($code)") else null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun capabilities(): NetworkCapabilities? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return cm.getNetworkCapabilities(cm.activeNetwork ?: return null)
    }

    private fun isOnline() = capabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    /** Wi-Fi-friendly: automatic downloads wait for an unmetered network (Wi-Fi, Ethernet). */
    private fun isUnmetered() = capabilities()?.let {
        it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    } == true

    private companion object {
        const val MAX_BYTES = 3 * 1024 * 1024
        /** A game with no box art on the server is asked about again after 30 days (or on Refresh). */
        const val RETRY_MISSES_MS = 30L * 24 * 3600 * 1000
    }
}
