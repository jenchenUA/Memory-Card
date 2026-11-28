package ua.jenchen.saveshelf.data.cloud

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface DriveConnection {
    data object Disconnected : DriveConnection
    data class Connected(val account: String?) : DriveConnection
}

/** Result of asking for Drive access: either a token, or a consent screen the UI must show. */
sealed interface AuthorizeOutcome {
    data class Authorized(val account: String?) : AuthorizeOutcome
    data class NeedsConsent(val pendingIntent: PendingIntent) : AuthorizeOutcome
}

/**
 * Drive access through Google Identity AuthorizationClient (design §6, §12): only the drive.appdata
 * scope, no passwords, tokens managed by Play services. Needs an Android OAuth client registered for
 * the package name + signing certificate SHA-1 in Google Cloud Console (docs/drive-setup.md).
 *
 * "Connected" is remembered locally so the app does not show consent on its own; tokens are fetched
 * silently afterwards.
 */
class GoogleDriveAuth(private val context: Context) : DriveTokenProvider {

    private val prefs = context.getSharedPreferences("saveshelf_drive", Context.MODE_PRIVATE)
    private val client get() = Identity.getAuthorizationClient(context)
    private val mutex = Mutex()
    private var cachedToken: String? = null

    private val _connection = MutableStateFlow(
        if (prefs.getBoolean(KEY_CONNECTED, false)) DriveConnection.Connected(prefs.getString(KEY_ACCOUNT, null)) else DriveConnection.Disconnected,
    )
    val connection: StateFlow<DriveConnection> = _connection.asStateFlow()

    private val request: AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DriveCloudProvider.SCOPE_APPDATA))).build()

    /** Starts connecting; if Google needs the user's consent, the UI launches the returned intent. */
    suspend fun authorize(): AuthorizeOutcome {
        val result = try {
            client.authorize(request).await()
        } catch (e: ApiException) {
            throw DriveAuthException(describe(e))
        }
        return if (result.hasResolution()) {
            AuthorizeOutcome.NeedsConsent(result.pendingIntent ?: error("Google returned no consent screen"))
        } else {
            remember(result)
            AuthorizeOutcome.Authorized(result.accountEmail())
        }
    }

    /** Completes [authorize] after the consent screen returned [data]; throws with Google's reason on failure. */
    fun completeConsent(data: Intent?) {
        val result = try {
            client.getAuthorizationResultFromIntent(data)
        } catch (e: ApiException) {
            throw DriveAuthException(describe(e))
        }
        remember(result)
    }

    fun disconnect() {
        cachedToken?.let { t -> runCatching { client.clearToken(ClearTokenRequest.builder().setToken(t).build()) } }
        cachedToken = null
        prefs.edit().clear().apply()
        _connection.value = DriveConnection.Disconnected
    }

    override suspend fun token(): String = mutex.withLock {
        cachedToken?.let { return it }
        if (_connection.value is DriveConnection.Disconnected) throw DriveAuthException("Google Drive is not connected")
        val result = client.authorize(request).await()
        if (result.hasResolution()) throw DriveAuthException("Google Drive needs to be connected again")
        remember(result)
        cachedToken ?: throw DriveAuthException("Google issued no access token")
    }

    override suspend fun invalidate(token: String) = mutex.withLock {
        if (cachedToken == token) cachedToken = null
        runCatching { client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await() }
        Unit
    }

    private fun remember(result: AuthorizationResult) {
        cachedToken = result.accessToken
        val account = result.accountEmail()
        prefs.edit().putBoolean(KEY_CONNECTED, true).putString(KEY_ACCOUNT, account).apply()
        _connection.value = DriveConnection.Connected(account)
    }

    private fun describe(e: ApiException): String = when {
        // Play services reports an unregistered package/SHA-1 either as DEVELOPER_ERROR or as
        // INTERNAL_ERROR with status UNREGISTERED_ON_API_CONSOLE.
        e.statusCode == CommonStatusCodes.DEVELOPER_ERROR || e.message.orEmpty().contains("UNREGISTERED_ON_API_CONSOLE") ->
            "Google did not recognise the app (DEVELOPER_ERROR): check the Android OAuth client (package and SHA-1) in Google Cloud"
        e.statusCode == CommonStatusCodes.CANCELED || e.statusCode == 16 /* cancelled by the user */ -> "Connection cancelled"
        e.statusCode == CommonStatusCodes.NETWORK_ERROR -> "No connection to Google"
        else -> "Google: ${CommonStatusCodes.getStatusCodeString(e.statusCode)} ${e.message.orEmpty()}".trim()
    }

    @Suppress("DEPRECATION")
    private fun AuthorizationResult.accountEmail(): String? = toGoogleSignInAccount()?.email

    private companion object {
        const val KEY_CONNECTED = "connected"
        const val KEY_ACCOUNT = "account"
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
