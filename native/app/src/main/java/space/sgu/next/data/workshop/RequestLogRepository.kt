package space.sgu.next.data.workshop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.character.CardFields
import java.io.File

data class RequestLogEntry(
    val id: String = CardFields.shortId("log"),
    val timestamp: Long = System.currentTimeMillis(),
    val characterId: String = "",
    val characterName: String = "",
    val modelName: String = "",
    val providerName: String = "",
    val requestPayload: String = "",
    val responseText: String = "",
    val error: String? = null,
    val durationMs: Long = 0L,
)

/**
 * Persistent AI request & response log repository (`files/logs/request-logs.json`).
 * Retains the latest [MAX_ENTRIES] entries so the user can inspect and copy the full
 * request payload and AI response from Settings > 요청 기록.
 */
class RequestLogRepository(
    private val file: File,
) {
    private val mutex = Mutex()
    private val _entries = MutableStateFlow<List<RequestLogEntry>>(emptyList())
    val entries: StateFlow<List<RequestLogEntry>> = _entries.asStateFlow()

    suspend fun refresh() {
        val loaded = mutex.withLock {
            withContext(Dispatchers.IO) {
                val raw = AtomicFileStore.readTextOrNull(file)
                parseEntries(JsonCodec.parseObjectOrNull(raw))
            }
        }
        _entries.value = loaded
    }

    suspend fun append(entry: RequestLogEntry) {
        mutex.withLock {
            val next = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
            persist(next)
            _entries.value = next
        }
    }

    suspend fun delete(id: String) {
        mutex.withLock {
            val next = _entries.value.filterNot { it.id == id }
            persist(next)
            _entries.value = next
        }
    }

    suspend fun clearAll() {
        mutex.withLock {
            persist(emptyList())
            _entries.value = emptyList()
        }
    }

    private suspend fun persist(list: List<RequestLogEntry>) {
        val root = buildJsonObject {
            put(
                "entries",
                JsonArray(
                    list.map { e ->
                        buildJsonObject {
                            put("id", e.id)
                            put("timestamp", e.timestamp)
                            put("characterId", e.characterId)
                            put("characterName", e.characterName)
                            put("modelName", e.modelName)
                            put("providerName", e.providerName)
                            put("requestPayload", e.requestPayload)
                            put("responseText", e.responseText)
                            e.error?.let { put("error", it) }
                            put("durationMs", e.durationMs)
                        }
                    },
                ),
            )
        }
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(root))
        }
    }

    private fun parseEntries(root: JsonObject?): List<RequestLogEntry> {
        if (root == null) return emptyList()
        return root.objList("entries").map { o ->
            RequestLogEntry(
                id = o.string("id").ifBlank { CardFields.shortId("log") },
                timestamp = o.longOrNull("timestamp") ?: 0L,
                characterId = o.string("characterId"),
                characterName = o.string("characterName"),
                modelName = o.string("modelName"),
                providerName = o.string("providerName"),
                requestPayload = o.string("requestPayload"),
                responseText = o.string("responseText"),
                error = o.stringOrNull("error"),
                durationMs = o.longOrNull("durationMs") ?: 0L,
            )
        }
    }

    companion object {
        private const val MAX_ENTRIES = 80

        fun formatMessagesPayload(
            messages: List<PromptMessage>,
            modelName: String,
            providerName: String,
            jsonMode: Boolean,
        ): String = buildString {
            appendLine("=== Model: $modelName ($providerName) | jsonMode=$jsonMode ===")
            messages.forEachIndexed { idx, msg ->
                appendLine()
                appendLine("[$idx] role: ${msg.role}" + if (msg.images.isNotEmpty()) " (+${msg.images.size} images)" else "")
                appendLine(msg.text)
            }
        }.trim()
    }
}
