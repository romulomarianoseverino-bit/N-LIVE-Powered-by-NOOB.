package com.example.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.example.data.local.SecureTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Official OAuth 2.0 PKCE authentication flow (RFC 8252) for YouTube Data API v3.
 * Uses Chrome Custom Tabs and stores tokens encrypted via Android Keystore AES-256-GCM.
 */
class YouTubeOAuthManager(
    private val context: Context,
    private val tokenStore: SecureTokenStore,
    private val apiService: YouTubeApiService
) {
    private val httpClient = OkHttpClient()
    private val prefs = context.getSharedPreferences("livepulse_pkce_state", Context.MODE_PRIVATE)

    companion object {
        const val REDIRECT_URI = "com.aistudio.livepulsestudio.kxmpzq:/oauth2redirect"
        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val REVOKE_ENDPOINT = "https://oauth2.googleapis.com/revoke"
        private val SCOPES = listOf(
            "https://www.googleapis.com/auth/youtube",
            "https://www.googleapis.com/auth/youtube.force-ssl",
            "https://www.googleapis.com/auth/youtube.upload"
        )
    }

    fun launchAuthorizationFlow(activityContext: Context, clientId: String): Result<Unit> {
        val cleanId = clientId.trim()
        if (cleanId.isBlank()) {
            return Result.failure(IllegalArgumentException("Informe o ID do cliente OAuth para aplicativo Web, criado no mesmo projeto Google Cloud da API do YouTube."))
        }
        if (!cleanId.endsWith(".apps.googleusercontent.com")) {
            return Result.failure(IllegalArgumentException("O ID informado não parece ser um OAuth Client ID válido do Google. Use o ID completo terminado em .apps.googleusercontent.com."))
        }
        val verifier = generateCodeVerifier()
        val challenge = generateCodeChallenge(verifier)
        val state = generateCodeVerifier().take(24)

        prefs.edit()
            .putString("verifier", verifier)
            .putString("state", state)
            .putString("client_id", cleanId)
            .apply()

        val authUri = Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", cleanId)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPES.joinToString(" "))
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "select_account consent")
            .appendQueryParameter("login_hint", "romulomarianoseverino@gmail.com")
            .build()

        return runCatching {
            val customTabsIntent = CustomTabsIntent.Builder().build()
            customTabsIntent.launchUrl(activityContext, authUri)
        }
    }

    suspend fun handleAuthRedirect(intent: Intent?): Result<SecureTokenStore.OAuthTokens> = withContext(Dispatchers.IO) {
        val uri = intent?.data ?: return@withContext Result.failure(IllegalStateException("URI de retorno OAuth ausente"))
        val expectedRedirect = Uri.parse(REDIRECT_URI)
        if (
            uri.scheme != expectedRedirect.scheme ||
            uri.host != expectedRedirect.host ||
            uri.path.orEmpty() != expectedRedirect.path.orEmpty() ||
            uri.port != expectedRedirect.port
        ) {
            return@withContext Result.failure(IllegalStateException("URI não pertence exatamente ao fluxo OAuth"))
        }
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("Autorização recusada: $error"))
        }
        val code = uri.getQueryParameter("code")
            ?: return@withContext Result.failure(IllegalStateException("Código de autorização ausente"))
        val returnedState = uri.getQueryParameter("state")
        val expectedState = prefs.getString("state", null)
        if (expectedState.isNullOrBlank() || returnedState.isNullOrBlank() ||
            !MessageDigest.isEqual(
                expectedState.toByteArray(Charsets.UTF_8),
                returnedState.toByteArray(Charsets.UTF_8)
            )
        ) {
            return@withContext Result.failure(IllegalStateException("Validação de state OAuth falhou ou expirou"))
        }
        val verifier = prefs.getString("verifier", null)
            ?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(IllegalStateException("Code verifier PKCE expirado"))
        val clientId = prefs.getString("client_id", null)
            ?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(IllegalStateException("OAuth Client ID ausente; reinicie a conexão."))

        val form = FormBody.Builder()
            .add("code", code)
            .add("client_id", clientId)
            .add("redirect_uri", REDIRECT_URI)
            .add("grant_type", "authorization_code")
            .add("code_verifier", verifier)
            .build()

        val req = Request.Builder().url(TOKEN_ENDPOINT).post(form).build()
        val response = httpClient.newCall(req).execute()
        val bodyStr = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
            return@withContext Result.failure(IllegalStateException("Erro ao trocar token (${response.code}): $bodyStr"))
        }

        val json = JSONObject(bodyStr)
        val accessToken = json.optString("access_token")
        if (accessToken.isBlank()) {
            return@withContext Result.failure(IllegalStateException("O Google não retornou um token de acesso válido."))
        }
        val refreshToken = json.optString("refresh_token").ifBlank {
            tokenStore.loadTokens().refreshToken
        }
        val expiresInSec = json.optLong("expires_in", 3600L)
        val expiresAt = System.currentTimeMillis() + expiresInSec * 1000L

        var channelId = ""
        var channelTitle = ""
        runCatching {
            val chResp = apiService.getMyChannel("Bearer $accessToken")
            val ch = chResp.body()?.items?.firstOrNull()
            channelId = ch?.id.orEmpty()
            channelTitle = ch?.snippet?.title.orEmpty()
        }

        val tokens = SecureTokenStore.OAuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtMs = expiresAt,
            channelId = channelId,
            channelTitle = channelTitle
        )
        val saveResult = runCatching { tokenStore.saveTokens(tokens) }
        if (saveResult.isFailure) {
            return@withContext Result.failure(
                saveResult.exceptionOrNull() ?: IllegalStateException("Não foi possível salvar os tokens com segurança.")
            )
        }
        prefs.edit().clear().apply()
        Result.success(tokens)
    }

    suspend fun getValidAccessToken(clientId: String): String? = withContext(Dispatchers.IO) {
        val current = tokenStore.loadTokens()
        if (current.isValid) return@withContext current.accessToken
        if (current.refreshToken.isBlank() || clientId.isBlank()) return@withContext null

        val form = FormBody.Builder()
            .add("client_id", clientId.trim())
            .add("refresh_token", current.refreshToken)
            .add("grant_type", "refresh_token")
            .build()

        val req = Request.Builder().url(TOKEN_ENDPOINT).post(form).build()
        val resp = runCatching { httpClient.newCall(req).execute() }.getOrNull() ?: return@withContext null
        val bodyStr = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) return@withContext null

        val json = runCatching { JSONObject(bodyStr) }.getOrNull() ?: return@withContext null
        val newAccess = json.optString("access_token")
        if (newAccess.isBlank()) return@withContext null
        val expiresAt = System.currentTimeMillis() + json.optLong("expires_in", 3600L) * 1000L
        val updated = current.copy(accessToken = newAccess, expiresAtMs = expiresAt)
        tokenStore.saveTokens(updated)
        newAccess
    }

    suspend fun disconnect(): Unit = withContext(Dispatchers.IO) {
        val current = tokenStore.loadTokens()
        if (current.accessToken.isNotBlank()) {
            runCatching {
                val form = FormBody.Builder().add("token", current.accessToken).build()
                httpClient.newCall(Request.Builder().url(REVOKE_ENDPOINT).post(form).build()).execute()
            }
        }
        tokenStore.clearTokens()
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
