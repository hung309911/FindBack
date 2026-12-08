package com.findback.app.data.remote

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

object GoogleAuth {
    suspend fun signIn(context: Context): String {
        val resource = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName,
        )
        require(resource != 0) {
            "Google sign-in is not configured in this build. Please use email and password."
        }
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(context.getString(resource))
            .build()
        val response = CredentialManager.create(context).getCredential(
            context,
            GetCredentialRequest.Builder().addCredentialOption(option).build(),
        )
        val credential = response.credential
        require(
            credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL,
        ) {
            "A Google credential was not returned."
        }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }
}
