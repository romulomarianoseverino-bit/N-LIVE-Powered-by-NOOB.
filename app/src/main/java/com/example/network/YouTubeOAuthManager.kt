package com.example.network

import android.content.Context
import android.content.Intent
import androidx.activity.result.IntentSenderRequest
import com.example.data.local.SecureTokenStore
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Native Google authorization for YouTube Data API v3.
 *
 * Account selection and consent are handled by Google Play services.
 * Access tokens are encrypted with Android Keystore AES-256-GCM.
 * No OAuth client ID is entered or stored in the app settings.
 */
class YouTubeOAuthManager(
    private val context: Context,
    private val tokenStore: SecureTokenStore,
    private val apiService: YouTubeApiService
) {
    companion object {
        private val YOUTUBE_SCOPES = listOf(
            // Gerenciar transmissões, canal e recursos do YouTube Data API.
            Scope("https://www.googleapis.com/auth/youtube"),
            // Mantido para as funções de envio de vídeos do aplicativo.
            Scope("https://www.googleapis.com/auth/youtube.upload")
        )
        private const val ACCESS_TOKEN_LIFETIME_MS = 55L * 60L * 1000L
    }

    private fun authorizationRequest(forceAccountChooser: Boolean = false): AuthorizationRequest {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(YOUTUBE_SCOPES)
        if (forceAccountChooser) {
            builder.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
        }
        return builder.build()
    }

    /**
     * Starts Google's native account/consent flow. If authorization was already
     * granted, Google may return an access token without showing a chooser.
     * The UI can revoke the previous grant first when the user explicitly
     * chooses to switch accounts.
     */
    fun launchAuthorizationFlow(
        activityContext: Context,
        onResolution: (IntentSenderRequest) -> Unit,
        onAuthorized: (String) -> Unit,
        onFailure: (Throwable) -> Unit
    ) {
        Identity.getAuthorizationClient(activityContext)
            .authorize(authorizationRequest(forceAccountChooser = true))
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (pendingIntent == null) {
                        onFailure(IllegalStateException("O Google não forneceu a confirmação de autorização."))
                    } else {
                        onResolution(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    }
                } else {
                    val accessToken = result.accessToken
                    if (accessToken.isNullOrBlank()) {
                        onFailure(IllegalStateException("O Google não retornou um token de acesso."))
                    } else {
                        onAuthorized(accessToken)
                    }
                }
            }
            .addOnFailureListener { error -> onFailure(error) }
    }

    suspend fun handleAuthorizationResult(
        activityContext: Context,
        intent: Intent?
    ): Result<SecureTokenStore.OAuthTokens> = withContext(Dispatchers.IO) {
        if (intent == null) {
            return@withContext Result.failure(
                IllegalStateException("O Google não retornou os dados da autorização.")
            )
        }
        val authorization = runCatching {
            Identity.getAuthorizationClient(activityContext)
                .getAuthorizationResultFromIntent(intent)
        }.getOrElse { return@withContext Result.failure(it) }

        val accessToken = authorization.accessToken?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(
                IllegalStateException("O Google não retornou um token de acesso válido.")
            )
        persistAccessToken(accessToken)
    }

    suspend fun persistAccessToken(
        accessToken: String
    ): Result<SecureTokenStore.OAuthTokens> = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("O Google retornou um token de acesso vazio.")
            )
        }

        var channelId = ""
        var channelTitle = ""
        runCatching {
            val response = apiService.getMyChannel("Bearer $accessToken")
            val channel = response.body()?.items?.firstOrNull()
            channelId = channel?.id.orEmpty()
            channelTitle = channel?.snippet?.title.orEmpty()
        }

        val tokens = SecureTokenStore.OAuthTokens(
            accessToken = accessToken,
            refreshToken = "",
            expiresAtMs = System.currentTimeMillis() + ACCESS_TOKEN_LIFETIME_MS,
            channelId = channelId,
            channelTitle = channelTitle
        )
        runCatching { tokenStore.saveTokens(tokens) }
            .fold(
                onSuccess = { Result.success(tokens) },
                onFailure = { Result.failure(it) }
            )
    }

    /**
     * Reuses a still-valid encrypted token. Once it expires, asks Google for
     * authorization again; if user interaction is required, returns null so
     * the UI can ask the user to reconnect instead of launching UI in background.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun getValidAccessToken(legacyClientId: String = ""): String? =
        withContext(Dispatchers.IO) {
            val cached = tokenStore.loadTokens()
            if (cached.isValid) return@withContext cached.accessToken

            val authorization = runCatching {
                Tasks.await(
                    Identity.getAuthorizationClient(context).authorize(authorizationRequest()),
                    30,
                    TimeUnit.SECONDS
                )
            }.getOrNull() ?: return@withContext null

            if (authorization.hasResolution()) return@withContext null
            val accessToken = authorization.accessToken?.takeIf { it.isNotBlank() }
                ?: return@withContext null
            val saved = persistAccessToken(accessToken)
            saved.getOrNull()?.accessToken
        }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        val current = tokenStore.loadTokens()
        if (current.accessToken.isNotBlank()) {
            runCatching {
                Tasks.await(
                    Identity.getAuthorizationClient(context)
                        .clearToken(ClearTokenRequest.builder().setToken(current.accessToken).build()),
                    30,
                    TimeUnit.SECONDS
                )
            }
        }
        tokenStore.clearTokens()
    }
}
