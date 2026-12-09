package com.z1makoff.sport.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google sign-in for Drive through Google Play services (AuthorizationClient).
 * No client id lives in the app: Google matches the app by package name and the
 * SHA-1 of the signing key, registered once as an "Android" OAuth client.
 */
object DriveAuth {
    const val SCOPE = "https://www.googleapis.com/auth/drive.file"

    sealed interface Result {
        data class Token(val token: String) : Result
        /** The user has to pick an account / allow access on a Google screen. */
        data class NeedsConsent(val intent: PendingIntent) : Result
        data class Failed(val message: String) : Result
    }

    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE)))
        .build()

    suspend fun authorize(context: Context): Result = try {
        toResult(Identity.getAuthorizationClient(context).authorize(request()).await())
    } catch (e: ApiException) {
        Result.Failed(explain(e))
    } catch (e: Exception) {
        Result.Failed(e.message ?: e.toString())
    }

    /** Result of the Google consent screen. */
    fun fromIntent(context: Context, data: Intent?): Result = try {
        toResult(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))
    } catch (e: ApiException) {
        Result.Failed(explain(e))
    }

    suspend fun clearToken(context: Context, token: String) {
        runCatching {
            Identity.getAuthorizationClient(context)
                .clearToken(ClearTokenRequest.builder().setToken(token).build())
                .await()
        }
    }

    private fun toResult(r: AuthorizationResult): Result {
        val pending = r.pendingIntent
        if (r.hasResolution() && pending != null) return Result.NeedsConsent(pending)
        val token = r.accessToken
        return if (token != null) Result.Token(token) else Result.Failed("Google не выдал доступ")
    }

    private fun explain(e: ApiException): String = when (e.statusCode) {
        10 -> "Google Cloud ещё не настроен для приложения (нет OAuth-клиента Android с этим SHA-1). Смотри инструкцию в описании."
        7 -> "Нет интернета"
        12501, 16 -> "Вход отменён"
        else -> "Ошибка Google (${e.statusCode}): ${e.message}"
    }
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
