package space.sgu.next.data.drive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.backup.BackupPreview
import space.sgu.next.data.backup.BackupRepository
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

data class DriveConnectionState(
    val loaded: Boolean = false,
    val clientIdConfigured: Boolean = false,
    val clientIdPreview: String = "",
    val hasClientSecret: Boolean = false,
    val connected: Boolean = false,
    val accountEmail: String = "",
    val folderName: String = GoogleDriveService.DRIVE_FOLDER_NAME,
    val folderId: String = "",
    val lastBackupAt: Long = 0L,
)

data class DriveUploadResult(
    val folderId: String,
    val fileId: String,
    val fileName: String,
    val overwritten: Boolean,
    val bytes: Int,
    val uploadedAt: Long,
)

data class DriveDownloadResult(
    val folderId: String,
    val fileId: String?,
    val fileName: String?,
    val modifiedTime: String?,
    val rawJson: String?,
    val preview: BackupPreview?,
)

data class OAuthClientCredentials(
    val clientId: String,
    val clientSecret: String,
)

/**
 * Direct Google Drive OAuth 2.0 (PKCE + loopback) + Drive v3 REST integration.
 *
 * - Scope: `drive.file` + `userinfo.email` (only accesses folders/files created by Nami next).
 * - Creates a dedicated folder (`Nami next`) in Google Drive on backup or restore.
 * - Overwrites the single backup file (`nami-next-backup.json`) in place on backup.
 * - Stores OAuth tokens & client credentials encrypted inside [SecretVault].
 */
class GoogleDriveService(
    private val secretVault: SecretVault,
    private val backupRepository: BackupRepository,
) {
    private val _state = MutableStateFlow(DriveConnectionState())
    val state: StateFlow<DriveConnectionState> = _state.asStateFlow()

    suspend fun refreshState() {
        secretVault.loadIfNeeded()
        val clientId = secretVault.get(KEY_CLIENT_ID).orEmpty()
        val clientSecret = secretVault.get(KEY_CLIENT_SECRET).orEmpty()
        val refreshToken = secretVault.get(KEY_REFRESH_TOKEN).orEmpty()
        val email = secretVault.get(KEY_EMAIL).orEmpty()
        val folderId = secretVault.get(KEY_FOLDER_ID).orEmpty()
        val lastAt = secretVault.get(KEY_LAST_BACKUP_AT)?.toLongOrNull() ?: 0L

        _state.value = DriveConnectionState(
            loaded = true,
            clientIdConfigured = clientId.isNotBlank(),
            clientIdPreview = maskClientId(clientId),
            hasClientSecret = clientSecret.isNotBlank(),
            connected = clientId.isNotBlank() && refreshToken.isNotBlank(),
            accountEmail = email,
            folderName = DRIVE_FOLDER_NAME,
            folderId = folderId,
            lastBackupAt = lastAt,
        )
    }

    suspend fun saveClientCredentials(clientId: String, clientSecret: String) {
        val cleanId = clientId.trim()
        val cleanSecret = clientSecret.trim()
        require(cleanId.isNotBlank()) { "OAuth 클라이언트 ID를 입력해 주세요." }

        secretVault.put(KEY_CLIENT_ID, cleanId)
        if (cleanSecret.isNotBlank()) {
            secretVault.put(KEY_CLIENT_SECRET, cleanSecret)
        } else {
            secretVault.remove(KEY_CLIENT_SECRET)
        }
        refreshState()
    }

    /**
     * Parses a Google Cloud Console `client_secret_*.json` file (`installed` or `web` object).
     */
    fun parseClientSecretJson(rawJson: String): OAuthClientCredentials {
        val root = JsonCodec.parseObjectOrNull(rawJson) ?: error("올바른 JSON 파일이 아니에요.")
        val inner = root.obj("installed") ?: root.obj("web") ?: root
        val clientId = inner.string("client_id").trim()
        val clientSecret = inner.string("client_secret").trim()
        if (clientId.isBlank()) error("JSON 안에 client_id가 없어요. Google Cloud 데스크톱 OAuth JSON인지 확인해 주세요.")
        return OAuthClientCredentials(clientId = clientId, clientSecret = clientSecret)
    }

    suspend fun disconnect() {
        secretVault.remove(KEY_REFRESH_TOKEN)
        secretVault.remove(KEY_ACCESS_TOKEN)
        secretVault.remove(KEY_EXPIRES_AT)
        secretVault.remove(KEY_EMAIL)
        secretVault.remove(KEY_FOLDER_ID)
        secretVault.remove(KEY_FILE_ID)
        refreshState()
    }

    /**
     * Runs loopback OAuth 2.0 + PKCE login:
     * 1. Binds a local ephemeral port on 127.0.0.1.
     * 2. Calls [onAuthUrlReady] so the UI opens the system browser (and displays the URL as fallback).
     * 3. Waits for Google's redirect, exchanges code for refresh/access tokens, ensures `Nami next` folder.
     */
    suspend fun signInWithBrowser(
        onAuthUrlReady: (String) -> Unit,
    ): DriveConnectionState = withContext(Dispatchers.IO) {
        val clientId = secretVault.get(KEY_CLIENT_ID)?.trim().orEmpty()
        val clientSecret = secretVault.get(KEY_CLIENT_SECRET)?.trim().orEmpty()
        if (clientId.isBlank()) error("먼저 Google OAuth 클라이언트 ID를 저장해 주세요.")

        val verifier = generateCodeVerifier()
        val challenge = codeChallengeS256(verifier)
        val oauthState = UUID.randomUUID().toString().replace("-", "")

        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        server.soTimeout = 180_000
        val redirectUri = "http://127.0.0.1:${server.localPort}/callback"

        val authUrl = buildString {
            append("https://accounts.google.com/o/oauth2/v2/auth")
            append("?client_id=").append(urlEncode(clientId))
            append("&redirect_uri=").append(urlEncode(redirectUri))
            append("&response_type=code")
            append("&scope=").append(urlEncode(OAUTH_SCOPES))
            append("&access_type=offline")
            append("&prompt=consent")
            append("&code_challenge=").append(urlEncode(challenge))
            append("&code_challenge_method=S256")
            append("&state=").append(urlEncode(oauthState))
        }

        val authCode = try {
            onAuthUrlReady(authUrl)
            awaitCallbackCode(server, oauthState)
        } finally {
            runCatching { server.close() }
        }

        val tokenParams = mutableMapOf(
            "code" to authCode,
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "grant_type" to "authorization_code",
            "code_verifier" to verifier,
        )
        if (clientSecret.isNotBlank()) {
            tokenParams["client_secret"] = clientSecret
        }

        val tokenRes = postForm("https://oauth2.googleapis.com/token", tokenParams)
        val accessToken = tokenRes.string("access_token")
        val refreshToken = tokenRes.string("refresh_token")
        val expiresIn = tokenRes.longOrNull("expires_in") ?: 3600L
        if (accessToken.isBlank()) error("Google 토큰 발급에 실패했어요.")

        secretVault.put(KEY_ACCESS_TOKEN, accessToken)
        secretVault.put(KEY_EXPIRES_AT, (System.currentTimeMillis() + (expiresIn - 60).coerceAtLeast(60) * 1000L).toString())
        if (refreshToken.isNotBlank()) {
            secretVault.put(KEY_REFRESH_TOKEN, refreshToken)
        }

        val email = fetchUserEmail(accessToken).orEmpty()
        if (email.isNotBlank()) {
            secretVault.put(KEY_EMAIL, email)
        }

        // Ensure the dedicated 'Nami next' folder exists immediately upon connection
        ensureBackupFolder(accessToken)
        refreshState()
        _state.value
    }

    /**
     * Ensures the `Nami next` folder exists on Google Drive, then uploads `nami-next-backup.json`
     * by overwriting the existing file in place (or creating it if not yet present).
     */
    suspend fun backupToDrive(includeSecrets: Boolean = true): DriveUploadResult = withContext(Dispatchers.IO) {
        val token = validAccessToken()
        val folderId = ensureBackupFolder(token)
        val jsonText = backupRepository.exportJson(includeSecrets = includeSecrets)
        val bytes = jsonText.toByteArray(Charsets.UTF_8)

        val existingFileId = findBackupFileId(token, folderId, exactOnly = true)
        val uploadedFileId: String
        val overwritten: Boolean

        if (existingFileId != null) {
            overwriteFileMedia(token, existingFileId, bytes)
            uploadedFileId = existingFileId
            overwritten = true
        } else {
            uploadedFileId = createJsonFileInFolder(token, folderId, BACKUP_FILE_NAME, bytes)
            overwritten = false
        }

        val now = System.currentTimeMillis()
        secretVault.put(KEY_FILE_ID, uploadedFileId)
        secretVault.put(KEY_LAST_BACKUP_AT, now.toString())
        refreshState()

        DriveUploadResult(
            folderId = folderId,
            fileId = uploadedFileId,
            fileName = BACKUP_FILE_NAME,
            overwritten = overwritten,
            bytes = bytes.size,
            uploadedAt = now,
        )
    }

    /**
     * Ensures the `Nami next` folder exists on Google Drive, then downloads the backup file inside it
     * for preview & user confirmation before restoring.
     */
    suspend fun fetchBackupFromDrive(): DriveDownloadResult = withContext(Dispatchers.IO) {
        val token = validAccessToken()
        val folderId = ensureBackupFolder(token)
        val fileMeta = findBackupFileMeta(token, folderId)
            ?: return@withContext DriveDownloadResult(
                folderId = folderId,
                fileId = null,
                fileName = null,
                modifiedTime = null,
                rawJson = null,
                preview = null,
            )

        val fileId = fileMeta.string("id")
        val fileName = fileMeta.string("name").ifBlank { BACKUP_FILE_NAME }
        val modifiedTime = fileMeta.stringOrNull("modifiedTime")
        val rawJson = downloadFileText(token, fileId)
        val preview = backupRepository.inspectBackup(rawJson)

        secretVault.put(KEY_FILE_ID, fileId)
        refreshState()

        DriveDownloadResult(
            folderId = folderId,
            fileId = fileId,
            fileName = fileName,
            modifiedTime = modifiedTime,
            rawJson = rawJson,
            preview = preview,
        )
    }

    private suspend fun validAccessToken(): String {
        val cached = secretVault.get(KEY_ACCESS_TOKEN).orEmpty()
        val expiresAt = secretVault.get(KEY_EXPIRES_AT)?.toLongOrNull() ?: 0L
        if (cached.isNotBlank() && System.currentTimeMillis() < expiresAt) {
            return cached
        }

        val clientId = secretVault.get(KEY_CLIENT_ID)?.trim().orEmpty()
        val clientSecret = secretVault.get(KEY_CLIENT_SECRET)?.trim().orEmpty()
        val refreshToken = secretVault.get(KEY_REFRESH_TOKEN)?.trim().orEmpty()
        if (clientId.isBlank() || refreshToken.isBlank()) {
            error("구글 드라이브에 먼저 로그인해 주세요.")
        }

        val params = mutableMapOf(
            "client_id" to clientId,
            "refresh_token" to refreshToken,
            "grant_type" to "refresh_token",
        )
        if (clientSecret.isNotBlank()) {
            params["client_secret"] = clientSecret
        }

        val res = postForm("https://oauth2.googleapis.com/token", params)
        val newAccess = res.string("access_token")
        val expiresIn = res.longOrNull("expires_in") ?: 3600L
        if (newAccess.isBlank()) error("구글 로그인 토큰 갱신에 실패했어요. 다시 로그인해 주세요.")

        secretVault.put(KEY_ACCESS_TOKEN, newAccess)
        secretVault.put(KEY_EXPIRES_AT, (System.currentTimeMillis() + (expiresIn - 60).coerceAtLeast(60) * 1000L).toString())
        return newAccess
    }

    private suspend fun ensureBackupFolder(accessToken: String): String {
        val cachedId = secretVault.get(KEY_FOLDER_ID)?.trim().orEmpty()
        if (cachedId.isNotBlank()) {
            val check = runCatching {
                requestJson(
                    method = "GET",
                    url = "https://www.googleapis.com/drive/v3/files/${urlEncode(cachedId)}?fields=id,name,trashed",
                    token = accessToken,
                )
            }.getOrNull()
            if (check != null && !check.boolean("trashed") && check.string("id").isNotBlank()) {
                return check.string("id")
            }
        }

        val query = "name='${escapeQuery(DRIVE_FOLDER_NAME)}' and mimeType='$FOLDER_MIME' and trashed=false"
        val list = requestJson(
            method = "GET",
            url = "https://www.googleapis.com/drive/v3/files?q=${urlEncode(query)}&fields=files(id,name)&spaces=drive&pageSize=10",
            token = accessToken,
        )
        val existingId = list.objList("files").firstOrNull()?.string("id").orEmpty()
        if (existingId.isNotBlank()) {
            secretVault.put(KEY_FOLDER_ID, existingId)
            return existingId
        }

        val body = buildJsonObject {
            put("name", DRIVE_FOLDER_NAME)
            put("mimeType", FOLDER_MIME)
        }
        val created = requestJson(
            method = "POST",
            url = "https://www.googleapis.com/drive/v3/files?fields=id,name",
            token = accessToken,
            bodyBytes = JsonCodec.encode(body).toByteArray(Charsets.UTF_8),
            contentType = "application/json; charset=UTF-8",
        )
        val createdId = created.string("id")
        if (createdId.isBlank()) error("구글 드라이브에 '$DRIVE_FOLDER_NAME' 폴더를 만들지 못했어요.")
        secretVault.put(KEY_FOLDER_ID, createdId)
        return createdId
    }

    private fun findBackupFileId(accessToken: String, folderId: String, exactOnly: Boolean): String? =
        findBackupFileMeta(accessToken, folderId, exactOnly)?.string("id")?.takeIf(String::isNotBlank)

    private fun findBackupFileMeta(
        accessToken: String,
        folderId: String,
        exactOnly: Boolean = false,
    ): JsonObject? {
        val exactQuery = "name='${escapeQuery(BACKUP_FILE_NAME)}' and '${escapeQuery(folderId)}' in parents and trashed=false"
        val exact = requestJson(
            method = "GET",
            url = "https://www.googleapis.com/drive/v3/files?q=${urlEncode(exactQuery)}&fields=files(id,name,modifiedTime)&orderBy=modifiedTime%20desc&pageSize=5",
            token = accessToken,
        ).objList("files").firstOrNull()
        if (exact != null || exactOnly) return exact

        // Fallback: if user placed a legacy .json backup inside 'Nami next' folder
        val anyJsonQuery = "'${escapeQuery(folderId)}' in parents and trashed=false and mimeType!='$FOLDER_MIME'"
        val candidates = requestJson(
            method = "GET",
            url = "https://www.googleapis.com/drive/v3/files?q=${urlEncode(anyJsonQuery)}&fields=files(id,name,modifiedTime)&orderBy=modifiedTime%20desc&pageSize=10",
            token = accessToken,
        ).objList("files")
        return candidates.firstOrNull { it.string("name").endsWith(".json", ignoreCase = true) }
    }

    private fun createJsonFileInFolder(
        accessToken: String,
        folderId: String,
        fileName: String,
        contentBytes: ByteArray,
    ): String {
        val boundary = "nami_boundary_${UUID.randomUUID().toString().replace("-", "")}"
        val metadata = buildJsonObject {
            put("name", fileName)
            put("parents", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(folderId)) })
        }
        val out = ByteArrayOutputStream()
        out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
        out.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(JsonCodec.encode(metadata).toByteArray(Charsets.UTF_8))
        out.write("\r\n--$boundary\r\n".toByteArray(Charsets.UTF_8))
        out.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(contentBytes)
        out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))

        val created = requestJson(
            method = "POST",
            url = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,modifiedTime",
            token = accessToken,
            bodyBytes = out.toByteArray(),
            contentType = "multipart/related; boundary=$boundary",
        )
        return created.string("id").ifBlank { error("백업 파일 업로드에 실패했어요.") }
    }

    private fun overwriteFileMedia(
        accessToken: String,
        fileId: String,
        contentBytes: ByteArray,
    ) {
        // Use POST + X-HTTP-Method-Override: PATCH for full compatibility with Android & JDK HttpURLConnection.
        requestJson(
            method = "POST",
            url = "https://www.googleapis.com/upload/drive/v3/files/${urlEncode(fileId)}?uploadType=media&fields=id,name,modifiedTime",
            token = accessToken,
            bodyBytes = contentBytes,
            contentType = "application/json; charset=UTF-8",
            extraHeaders = mapOf("X-HTTP-Method-Override" to "PATCH"),
        )
    }

    private fun downloadFileText(accessToken: String, fileId: String): String {
        val conn = openConnection(
            method = "GET",
            url = "https://www.googleapis.com/drive/v3/files/${urlEncode(fileId)}?alt=media",
            token = accessToken,
        )
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error(explainGoogleError(code, body))
            body
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchUserEmail(accessToken: String): String? = runCatching {
        requestJson(
            method = "GET",
            url = "https://www.googleapis.com/oauth2/v2/userinfo",
            token = accessToken,
        ).stringOrNull("email")
    }.getOrNull()

    private fun postForm(url: String, params: Map<String, String>): JsonObject {
        val formBody = params.entries.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        return requestJson(
            method = "POST",
            url = url,
            token = null,
            bodyBytes = formBody.toByteArray(Charsets.UTF_8),
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
        )
    }

    private fun requestJson(
        method: String,
        url: String,
        token: String?,
        bodyBytes: ByteArray? = null,
        contentType: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): JsonObject {
        val conn = openConnection(method, url, token, contentType, extraHeaders)
        return try {
            if (bodyBytes != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(bodyBytes.size)
                conn.outputStream.use { it.write(bodyBytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error(explainGoogleError(code, text))
            JsonCodec.parseObjectOrNull(text) ?: JsonObject(emptyMap())
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(
        method: String,
        url: String,
        token: String?,
        contentType: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 20_000
        readTimeout = 60_000
        setRequestProperty("Accept", "application/json")
        if (token != null) setRequestProperty("Authorization", "Bearer $token")
        if (contentType != null) setRequestProperty("Content-Type", contentType)
        extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
    }

    private fun awaitCallbackCode(server: ServerSocket, expectedState: String): String {
        while (true) {
            val socket = try {
                server.accept()
            } catch (e: CancellationException) {
                throw e
            } catch (_: java.net.SocketTimeoutException) {
                error("로그인 대기 시간(3분)이 지났어요. 다시 시도해 주세요.")
            }

            socket.use { client ->
                val requestLine = client.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                val rawTarget = requestLine.split(" ").getOrNull(1).orEmpty()
                if (!rawTarget.startsWith("/callback")) {
                    writeHttpHtml(client, 404, "Not Found")
                    return@use
                }

                val query = rawTarget.substringAfter('?', "")
                val params = parseQueryParams(query)
                val errorParam = params["error"]
                if (!errorParam.isNullOrBlank()) {
                    writeHttpHtml(
                        client,
                        200,
                        "<h2>구글 로그인이 취소되었어요 ($errorParam)</h2><p>이 창을 닫고 Nami next로 돌아가세요.</p>",
                    )
                    error("구글 로그인이 취소되었어요: $errorParam")
                }

                val returnedState = params["state"]
                val code = params["code"]
                if (returnedState != expectedState || code.isNullOrBlank()) {
                    writeHttpHtml(
                        client,
                        400,
                        "<h2>인증 정보가 올바르지 않아요</h2><p>이 창을 닫고 다시 시도해 주세요.</p>",
                    )
                    error("OAuth 인증 응답이 올바르지 않아요.")
                }

                writeHttpHtml(
                    client,
                    200,
                    "<h2>구글 드라이브 연동이 완료되었습니다!</h2><p>이 창을 닫고 Nami next로 돌아가세요.</p>",
                )
                return code
            }
        }
    }

    private fun writeHttpHtml(socket: java.net.Socket, status: Int, bodyHtml: String) {
        val html = "<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>Nami next</title>" +
            "<style>body{font-family:sans-serif;background:#FAF9F7;color:#141413;display:flex;align-items:center;justify-content:center;min-height:90vh;text-align:center;}</style>" +
            "</head><body><div>$bodyHtml</div></body></html>"
        val bodyBytes = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(header.toByteArray(Charsets.UTF_8))
            write(bodyBytes)
            flush()
        }
    }

    private fun explainGoogleError(code: Int, body: String): String {
        val parsed = JsonCodec.parseObjectOrNull(body)
        val detail = parsed?.stringOrNull("error_description")
            ?: parsed?.obj("error")?.stringOrNull("message")
            ?: parsed?.stringOrNull("error")
            ?: body.take(200)
        return "Google API 오류 ($code): ${detail.trim()}"
    }

    private fun maskClientId(id: String): String {
        val trimmed = id.trim()
        if (trimmed.length <= 16) return trimmed
        return trimmed.take(10) + "…" + trimmed.takeLast(8)
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun escapeQuery(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    companion object {
        const val DRIVE_FOLDER_NAME = "Nami next"
        const val BACKUP_FILE_NAME = "nami-next-backup.json"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val OAUTH_SCOPES = "https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/userinfo.email"

        private val P = SecretVault.INTERNAL_PREFIX + "gdrive_"
        private val KEY_CLIENT_ID = P + "client_id"
        private val KEY_CLIENT_SECRET = P + "client_secret"
        private val KEY_REFRESH_TOKEN = P + "refresh_token"
        private val KEY_ACCESS_TOKEN = P + "access_token"
        private val KEY_EXPIRES_AT = P + "expires_at"
        private val KEY_EMAIL = P + "email"
        private val KEY_FOLDER_ID = P + "folder_id"
        private val KEY_FILE_ID = P + "file_id"
        private val KEY_LAST_BACKUP_AT = P + "last_backup_at"

        fun generateCodeVerifier(): String {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun codeChallengeS256(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }

        fun parseQueryParams(query: String): Map<String, String> =
            query.split("&")
                .filter { it.isNotBlank() }
                .associate { pair ->
                    val idx = pair.indexOf('=')
                    if (idx < 0) {
                        URLDecoder.decode(pair, "UTF-8") to ""
                    } else {
                        URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                            URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                    }
                }
    }
}
