package com.example.data.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await

/** Google sign-in for the N LIVE app identity; YouTube OAuth remains a separate flow. */
class FirebaseGoogleAuthManager(context: Context) {
    private val appContext = context.applicationContext
    // Firebase is initialized by its Android provider in the real app. Keep access lazy
    // so Robolectric/unit-test processes without that provider can still construct the UI.
    private val auth: FirebaseAuth? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FirebaseApp.getApps(appContext).firstOrNull()?.let { FirebaseAuth.getInstance(it) }
    }
    private val credentialManager = CredentialManager.create(appContext)

    val currentUser: FirebaseUser?
        get() = auth?.currentUser

    private fun requireAuth(): FirebaseAuth = auth
        ?: throw IllegalStateException("O Firebase Authentication não foi inicializado neste dispositivo.")

    suspend fun signIn(context: Context): FirebaseUser {
        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(context.getString(R.string.default_web_client_id))
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        val result = credentialManager.getCredential(context, request)
        val credential = result.credential
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            throw IllegalStateException("O Google não retornou uma credencial de identificação válida.")
        }

        val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
        val firebaseCredential = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
        return requireAuth().signInWithCredential(firebaseCredential).await().user
            ?: throw IllegalStateException("O Firebase não retornou um usuário autenticado.")
    }

    suspend fun signOut(context: Context) {
        auth?.signOut()
        credentialManager.clearCredentialState(ClearCredentialStateRequest())
    }
}
