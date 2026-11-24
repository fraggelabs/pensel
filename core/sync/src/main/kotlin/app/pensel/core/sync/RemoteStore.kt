package app.pensel.core.sync

import java.io.File
import java.io.IOException

/** A file in the remote folder (Drive's hidden app folder). [version] grows with every change to the file. */
data class RemoteFile(
    val id: String,
    val name: String,
    val version: Long,
    val properties: Map<String, String> = emptyMap(),
)

/** The remote folder, as the sync engine needs it. [DriveRemoteStore] in the app; a fake in tests. */
interface RemoteStore {
    /** Every file in the folder. */
    suspend fun list(): List<RemoteFile>

    suspend fun download(id: String, target: File)

    /** A new file; [content] null leaves it empty. */
    suspend fun create(name: String, properties: Map<String, String>, content: File?, mimeType: String): RemoteFile

    /** New properties (merged with the old ones; a null value removes one) and, unless null, new content. */
    suspend fun update(id: String, properties: Map<String, String?>, content: File?, mimeType: String): RemoteFile

    suspend fun delete(id: String)
}

/** The remote side refused: [code] is the HTTP status. 401/403 → access is gone; 5xx/429 → try again later. */
class RemoteException(val code: Int, message: String) : IOException("HTTP $code: $message") {
    val accessDenied: Boolean get() = code == 401 || code == 403
}

/** No access token without asking the user (consent missing or withdrawn). */
class ConsentRequiredException : IOException("Drive access needs the user's consent")
