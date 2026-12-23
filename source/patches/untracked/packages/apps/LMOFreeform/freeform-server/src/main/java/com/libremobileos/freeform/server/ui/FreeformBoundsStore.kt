package com.libremobileos.freeform.server.ui

import android.os.Environment
import android.util.AtomicFile
import android.util.Slog
import com.android.internal.os.BackgroundThread
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

/**
 * Persists per-app, per-display-orientation freeform window bounds inside system_server.
 * Uses AtomicFile on /data/system/ so entries survive reboots without depending on CE unlock.
 */
object FreeformBoundsStore {
    private const val TAG = "LMOFreeform/BoundsStore"
    private const val FILE_NAME = "lmo_freeform_bounds.json"
    private const val MAX_ENTRIES = 128
    private const val SAVE_DEBOUNCE_MS = 250L

    data class SavedBounds(
        val width: Int,
        val height: Int,
        val x: Int,
        val y: Int,
        val updatedAt: Long
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, SavedBounds>()
    private var loaded = false
    private val storeFile = AtomicFile(File(Environment.getDataSystemDirectory(), FILE_NAME))

    private val flushRunnable = Runnable { flushToDisk() }

    private fun makeKey(packageName: String, userId: Int, isLandscape: Boolean): String {
        val ori = if (isLandscape) "land" else "port"
        return "$packageName:$userId:$ori"
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!storeFile.baseFile.exists()) return
            val raw = storeFile.readFully().toString(StandardCharsets.UTF_8)
            if (raw.isBlank()) return
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                val w = obj.optInt("w", 0)
                val h = obj.optInt("h", 0)
                val x = obj.optInt("x", 0)
                val y = obj.optInt("y", 0)
                val ts = obj.optLong("ts", 0L)
                if (w > 0 && h > 0) {
                    entries[k] = SavedBounds(w, h, x, y, ts)
                }
            }
        }.onFailure { e ->
            Slog.w(TAG, "Failed to read saved freeform bounds: ${e.message}")
        }
    }

    fun load(packageName: String, userId: Int, isLandscape: Boolean): SavedBounds? {
        if (packageName.isBlank()) return null
        val key = makeKey(packageName, userId, isLandscape)
        synchronized(lock) {
            ensureLoadedLocked()
            return entries[key]
        }
    }

    fun save(
        packageName: String,
        userId: Int,
        isLandscape: Boolean,
        width: Int,
        height: Int,
        x: Int,
        y: Int
    ) {
        if (packageName.isBlank() || width <= 0 || height <= 0) return
        val key = makeKey(packageName, userId, isLandscape)
        val now = System.currentTimeMillis()
        val changed: Boolean
        synchronized(lock) {
            ensureLoadedLocked()
            val prev = entries[key]
            if (prev != null && prev.width == width && prev.height == height && prev.x == x && prev.y == y) {
                return
            }
            entries[key] = SavedBounds(width, height, x, y, now)
            if (entries.size > MAX_ENTRIES) {
                val sorted = entries.entries.sortedBy { it.value.updatedAt }
                val dropCount = entries.size - MAX_ENTRIES
                for (i in 0 until dropCount) {
                    entries.remove(sorted[i].key)
                }
            }
            changed = true
        }
        if (changed) {
            val bgHandler = BackgroundThread.getHandler()
            bgHandler.removeCallbacks(flushRunnable)
            bgHandler.postDelayed(flushRunnable, SAVE_DEBOUNCE_MS)
        }
    }

    private fun flushToDisk() {
        val json = synchronized(lock) {
            val root = JSONObject()
            for ((k, v) in entries) {
                root.put(
                    k,
                    JSONObject()
                        .put("w", v.width)
                        .put("h", v.height)
                        .put("x", v.x)
                        .put("y", v.y)
                        .put("ts", v.updatedAt)
                )
            }
            root.toString()
        }
        var fos: FileOutputStream? = null
        try {
            fos = storeFile.startWrite()
            fos.write(json.toByteArray(StandardCharsets.UTF_8))
            storeFile.finishWrite(fos)
        } catch (e: Exception) {
            if (fos != null) {
                storeFile.failWrite(fos)
            }
            Slog.w(TAG, "Failed to save freeform bounds: ${e.message}")
        }
    }
}
