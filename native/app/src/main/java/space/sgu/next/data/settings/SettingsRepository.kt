package space.sgu.next.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import java.io.File

data class SettingsSummary(
    val loaded: Boolean = false,
    val hasExistingFile: Boolean = false,
    val userName: String = "",
    val creatorName: String = "",
    val providerCount: Int = 0,
    val modelCount: Int = 0,
)

/**
 * Legacy-compatible settings repository for files/settings.json.
 *
 * Preserves every unknown JSON key untouched and never writes or migrates files on load.
 */
class SettingsRepository(
    private val file: File,
) {
    private val mutex = Mutex()
    private val _raw = MutableStateFlow(JsonObject(emptyMap()))
    val raw: StateFlow<JsonObject> = _raw.asStateFlow()

    private val _summary = MutableStateFlow(SettingsSummary(loaded = false))
    val summary: StateFlow<SettingsSummary> = _summary.asStateFlow()

    suspend fun load() {
        mutex.withLock {
            val exists = file.isFile
            val parsed = if (exists) {
                JsonCodec.parseObjectOrNull(AtomicFileStore.readTextOrNull(file)) ?: JsonObject(emptyMap())
            } else {
                JsonObject(emptyMap())
            }
            _raw.value = parsed
            _summary.value = toSummary(parsed, hasExistingFile = exists)
        }
    }

    /** Explicit user-initiated patch; preserves all untouched keys and saves atomically. */
    suspend fun update(transform: (MutableMap<String, JsonElement>) -> Unit) {
        val next = mutex.withLock {
            val mutable = _raw.value.toMutableMap()
            transform(mutable)
            val updated = JsonObject(mutable)
            _raw.value = updated
            _summary.value = toSummary(updated, hasExistingFile = true)
            updated
        }
        AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(next))
    }

    private fun toSummary(obj: JsonObject, hasExistingFile: Boolean): SettingsSummary = SettingsSummary(
        loaded = true,
        hasExistingFile = hasExistingFile,
        userName = obj.string("userName").trim(),
        creatorName = obj.string("creatorName").trim(),
        providerCount = obj.objList("providers").size,
        modelCount = obj.objList("models").size,
    )
}
