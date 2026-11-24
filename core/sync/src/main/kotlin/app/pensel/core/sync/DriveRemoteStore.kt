package app.pensel.core.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Drive REST v3 over plain HTTPS, limited to the hidden app folder (decision 0010 D2, D3).
 *
 * [token] returns an access token; with `refresh = true` the previous one was rejected and must not be reused.
 * A rejected call is retried once with a fresh token.
 */
class DriveRemoteStore(private val token: suspend (refresh: Boolean) -> String) : RemoteStore {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private class DriveFile(val id: String, val name: String = "", val version: String = "0", val appProperties: Map<String, String> = emptyMap()) {
        fun toRemote() = RemoteFile(id, name, version.toLongOrNull() ?: 0, appProperties)
    }

    @Serializable
    private class FileList(val files: List<DriveFile> = emptyList(), val nextPageToken: String? = null)

    @Serializable
    private class About(val user: User? = null) {
        @Serializable class User(val emailAddress: String? = null)
    }

    override suspend fun list(): List<RemoteFile> {
        val out = ArrayList<RemoteFile>()
        var page: String? = null
        do {
            val url = "$Api/files?spaces=appDataFolder&pageSize=1000&fields=${enc("nextPageToken,files($Fields)")}" +
                (page?.let { "&pageToken=${enc(it)}" } ?: "")
            val list = json.decodeFromString<FileList>(call("GET", url).text())
            list.files.mapTo(out) { it.toRemote() }
            page = list.nextPageToken
        } while (page != null)
        return out
    }

    override suspend fun download(id: String, target: File) {
        call("GET", "$Api/files/${enc(id)}?alt=media").body?.let { bytes ->
            val tmp = File(target.parentFile, target.name + ".part")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) throw IOException("could not move $tmp") }
        } ?: throw IOException("empty download for $id")
    }

    override suspend fun create(name: String, properties: Map<String, String>, content: File?, mimeType: String): RemoteFile {
        val meta = buildJsonObject {
            put("name", name)
            put("parents", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("appDataFolder"))))
            put("appProperties", JsonObject(properties.mapValues { JsonPrimitive(it.value) }))
        }
        return upload("POST", "$Upload/files", meta, content, mimeType)
    }

    override suspend fun update(id: String, properties: Map<String, String?>, content: File?, mimeType: String): RemoteFile {
        val meta = buildJsonObject {
            put("appProperties", JsonObject(properties.mapValues { (_, v) -> v?.let(::JsonPrimitive) ?: JsonNull }))
        }
        return if (content == null) {
            json.decodeFromString<DriveFile>(call("PATCH", "$Api/files/${enc(id)}?fields=${enc(Fields)}", meta.toString().toByteArray(), JsonType).text()).toRemote()
        } else {
            upload("PATCH", "$Upload/files/${enc(id)}", meta, content, mimeType)
        }
    }

    override suspend fun delete(id: String) {
        call("DELETE", "$Api/files/${enc(id)}")
    }

    /** The signed-in account's address (shown in settings). */
    suspend fun accountEmail(): String? =
        json.decodeFromString<About>(call("GET", "$Api/about?fields=${enc("user(emailAddress)")}").text()).user?.emailAddress

    /** Resumable upload: one request for the metadata, one for the bytes (also fine for large drawings). */
    private suspend fun upload(method: String, url: String, meta: JsonObject, content: File?, mimeType: String): RemoteFile {
        val start = call(
            method, "$url?uploadType=resumable&fields=${enc(Fields)}", meta.toString().toByteArray(), JsonType,
            extraHeaders = mapOf("X-Upload-Content-Type" to mimeType),
        )
        val session = start.location ?: throw IOException("no upload session")
        val bytes = content?.readBytes() ?: ByteArray(0)
        val done = call("PUT", session, bytes, mimeType, authorize = false)
        return json.decodeFromString<DriveFile>(done.text()).toRemote()
    }

    private class Response(val body: ByteArray?, val location: String?) {
        fun text() = body?.decodeToString() ?: ""
    }

    private suspend fun call(
        method: String,
        url: String,
        body: ByteArray? = null,
        contentType: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        authorize: Boolean = true,
    ): Response {
        var refresh = false
        while (true) {
            val auth = if (authorize) token(refresh) else null
            val result = withContext(Dispatchers.IO) { send(method, url, body, contentType, extraHeaders, auth) }
            if (result is Result.Rejected && authorize && !refresh) { refresh = true; continue }
            return when (result) {
                is Result.Ok -> result.response
                is Result.Rejected -> throw result.error
                is Result.Failed -> throw result.error
            }
        }
    }

    private sealed interface Result {
        class Ok(val response: Response) : Result
        class Rejected(val error: RemoteException) : Result
        class Failed(val error: RemoteException) : Result
    }

    private fun send(method: String, url: String, body: ByteArray?, contentType: String?, headers: Map<String, String>, auth: String?): Result {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            if (method == "PATCH") {
                // HttpURLConnection has no PATCH; Google APIs accept the override header.
                conn.requestMethod = "POST"
                conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else {
                conn.requestMethod = method
            }
            auth?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                contentType?.let { conn.setRequestProperty("Content-Type", it) }
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val bytes = if (method == "DELETE" || code == 204) null else conn.inputStream.use { it.readBytes() }
                return Result.Ok(Response(bytes, conn.getHeaderField("Location")))
            }
            val message = conn.errorStream?.use { it.readBytes().decodeToString() }?.take(300) ?: conn.responseMessage.orEmpty()
            val error = RemoteException(code, message)
            return if (code == 401) Result.Rejected(error) else Result.Failed(error)
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        private const val Api = "https://www.googleapis.com/drive/v3"
        private const val Upload = "https://www.googleapis.com/upload/drive/v3"
        private const val Fields = "id,name,version,appProperties"
        private const val JsonType = "application/json; charset=UTF-8"
    }
}
