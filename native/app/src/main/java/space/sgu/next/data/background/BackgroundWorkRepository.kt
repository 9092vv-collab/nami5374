package space.sgu.next.data.background

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.obj
import space.sgu.next.data.settings.SettingsRepository

data class BackgroundSettings(
    val foregroundService: Boolean = true,
    val keepAwake: Boolean = false,
    val notifyOnComplete: Boolean = true,
)

data class BackgroundJob(
    val id: String,
    val title: String,
    val detail: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val startedAt: Long = System.currentTimeMillis(),
)

/**
 * Manages `settings.json["background"]`, optional Tavily web-search key (`search-tavily`),
 * and active background task tracking for both PC (system tray / hidden window) and Android (Foreground Service).
 */
class BackgroundWorkRepository(
    private val settingsRepository: SettingsRepository,
    private val secretVault: SecretVault,
    scope: CoroutineScope,
) {
    val settings: StateFlow<BackgroundSettings> = settingsRepository.raw
        .map(::parseSettings)
        .stateIn(scope, SharingStarted.Eagerly, parseSettings(settingsRepository.raw.value))

    private val _activeJobs = MutableStateFlow<List<BackgroundJob>>(emptyList())
    val activeJobs: StateFlow<List<BackgroundJob>> = _activeJobs.asStateFlow()

    suspend fun setForegroundService(enabled: Boolean) = updateFlag("foregroundService", enabled)

    suspend fun setKeepAwake(enabled: Boolean) = updateFlag("keepAwake", enabled)

    suspend fun setNotifyOnComplete(enabled: Boolean) = updateFlag("notifyOnComplete", enabled)

    suspend fun getTavilyApiKey(): String = secretVault.get(TAVILY_SECRET_KEY).orEmpty()

    suspend fun setTavilyApiKey(value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) {
            secretVault.remove(TAVILY_SECRET_KEY)
        } else {
            secretVault.put(TAVILY_SECRET_KEY, clean)
        }
    }

    fun startJob(id: String, title: String, detail: String = "", total: Int = 0) {
        _activeJobs.update { list ->
            val filtered = list.filterNot { it.id == id }
            filtered + BackgroundJob(id = id, title = title, detail = detail, done = 0, total = total)
        }
    }

    fun updateJob(id: String, detail: String? = null, done: Int? = null, total: Int? = null) {
        _activeJobs.update { list ->
            list.map { job ->
                if (job.id != id) {
                    job
                } else {
                    job.copy(
                        detail = detail ?: job.detail,
                        done = done ?: job.done,
                        total = total ?: job.total,
                    )
                }
            }
        }
    }

    fun finishJob(id: String) {
        var becameIdle = false
        _activeJobs.update { list ->
            val hadJobs = list.isNotEmpty()
            val next = list.filterNot { it.id == id }
            becameIdle = hadJobs && next.isEmpty()
            next
        }
        if (becameIdle && settings.value.notifyOnComplete) {
            val visible = PlatformBridge.isAppVisible?.invoke() ?: true
            if (!visible) {
                PlatformBridge.notifyWorkCompleted?.invoke(
                    "Nami next 작업이 끝났어요",
                    "창을 열어 결과를 확인하세요.",
                )
            }
        }
    }

    suspend fun <T> withJob(id: String, title: String, detail: String = "", block: suspend () -> T): T {
        startJob(id = id, title = title, detail = detail)
        return try {
            block()
        } finally {
            finishJob(id)
        }
    }

    private suspend fun updateFlag(key: String, value: Boolean) {
        settingsRepository.update { root ->
            val current = (root["background"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            current[key] = JsonPrimitive(value)
            root["background"] = JsonObject(current)
        }
    }

    private fun parseSettings(root: JsonObject): BackgroundSettings {
        val bg = root.obj("background") ?: return BackgroundSettings()
        return BackgroundSettings(
            foregroundService = bg.boolean("foregroundService", default = true),
            keepAwake = bg.boolean("keepAwake", default = false),
            notifyOnComplete = bg.boolean("notifyOnComplete", default = true),
        )
    }

    companion object {
        const val TAVILY_SECRET_KEY = "search-tavily"
    }
}
