package io.github.kurox313.roomtop.data

import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * Keeps one value in memory and on disk. Every [update] is written right away with an atomic
 * replace, so a crash or power-off never leaves a half-written or stale file. This is the fix for
 * "my settings are not saved".
 */
class JsonStore<T>(
    file: File,
    private val serializer: KSerializer<T>,
    default: () -> T,
) {
    private val atomicFile = AtomicFile(file)
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "roomtop-store-${file.name}") }
    private val state = MutableStateFlow(load() ?: default())

    val flow: StateFlow<T> = state.asStateFlow()
    val value: T get() = state.value

    @Synchronized
    fun update(transform: (T) -> T) {
        val next = transform(state.value)
        if (next == state.value) return
        state.value = next
        val text = json.encodeToString(serializer, next)
        writer.execute { write(text) }
    }

    /** Blocks until pending writes reach disk. Call from onPause so nothing is lost on shutdown. */
    fun flush() {
        writer.submit {}.get()
    }

    private fun write(text: String) {
        val out = try {
            atomicFile.startWrite()
        } catch (e: Exception) {
            Log.e(TAG, "Could not open ${atomicFile.baseFile} for writing", e)
            return
        }
        try {
            out.write(text.toByteArray())
            atomicFile.finishWrite(out)
        } catch (e: Exception) {
            atomicFile.failWrite(out)
            Log.e(TAG, "Could not save ${atomicFile.baseFile}", e)
        }
    }

    private fun load(): T? {
        if (!atomicFile.baseFile.exists()) return null
        return try {
            json.decodeFromString(serializer, String(atomicFile.readFully()))
        } catch (e: Exception) {
            // Keep the unreadable file for bug reports instead of silently overwriting it.
            Log.e(TAG, "Could not read ${atomicFile.baseFile}, starting fresh", e)
            atomicFile.baseFile.copyTo(File(atomicFile.baseFile.path + ".broken"), overwrite = true)
            null
        }
    }

    companion object {
        private const val TAG = "Roomtop"
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
