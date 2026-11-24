package app.pensel.core.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Access to the hidden Drive app folder through Play services' `AuthorizationClient` (decision 0010 D2).
 * The app is identified by package name and signing key, so there is no client id here.
 */
class DriveAuth(context: Context) {
    private val client = Identity.getAuthorizationClient(context.applicationContext)
    @Volatile private var lastToken: String? = null

    /** Either a token (access is granted) or the consent screen to show. */
    sealed interface Outcome {
        class Granted(val token: String) : Outcome
        class NeedsConsent(val intent: PendingIntent) : Outcome
    }

    private fun request(account: String?) = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DriveAppDataScope)))
        .apply { account?.let { setAccount(Account(it, "com.google")) } }
        .build()

    /** Asks for access; shows nothing. [account] picks the Google account once it is known. */
    suspend fun authorize(account: String?): Outcome = client.authorize(request(account)).await().toOutcome()

    /** The result of the consent screen started from [Outcome.NeedsConsent]. */
    fun consentResult(data: Intent?): Outcome = client.getAuthorizationResultFromIntent(data).toOutcome()

    /** A token for background work, or [ConsentRequiredException]. [refresh]: the last one was rejected. */
    suspend fun token(account: String?, refresh: Boolean): String {
        if (refresh) lastToken?.let { old -> runCatching { client.clearToken(ClearTokenRequest.builder().setToken(old).build()).await() } }
        return when (val o = authorize(account)) {
            is Outcome.Granted -> o.token.also { lastToken = it }
            is Outcome.NeedsConsent -> throw ConsentRequiredException()
        }
    }

    private fun AuthorizationResult.toOutcome(): Outcome {
        val pending = pendingIntent
        val token = accessToken
        return when {
            hasResolution() && pending != null -> Outcome.NeedsConsent(pending)
            token != null -> Outcome.Granted(token)
            else -> throw ConsentRequiredException()
        }
    }

    companion object {
        const val DriveAppDataScope = "https://www.googleapis.com/auth/drive.appdata"
    }
}

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
