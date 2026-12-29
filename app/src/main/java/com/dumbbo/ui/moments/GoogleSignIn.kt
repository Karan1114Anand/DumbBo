package com.dumbbo.ui.moments

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.security.MessageDigest
import java.util.UUID

/** Asks Android's Credential Manager for a Google ID token. [context] must be an activity. */
object GoogleSignIn {
    sealed interface Result {
        /** [nonce] is the raw value; Google was given its hash, and Supabase checks the two match. */
        class Token(val idToken: String, val nonce: String) : Result
        data object Cancelled : Result
        data object Failed : Result
    }

    suspend fun request(context: Context, webClientId: String): Result {
        val nonce = UUID.randomUUID().toString()
        val hashed = MessageDigest.getInstance("SHA-256").digest(nonce.toByteArray()).joinToString("") { "%02x".format(it) }
        val option = GetSignInWithGoogleOption.Builder(webClientId).setNonce(hashed).build()
        return try {
            val response = CredentialManager.create(context)
                .getCredential(context, GetCredentialRequest.Builder().addCredentialOption(option).build())
            val c = response.credential
            if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                Result.Token(GoogleIdTokenCredential.createFrom(c.data).idToken, nonce)
            } else {
                Result.Failed
            }
        } catch (_: GetCredentialCancellationException) {
            Result.Cancelled
        } catch (_: GetCredentialException) {
            Result.Failed
        } catch (_: GoogleIdTokenParsingException) {
            Result.Failed
        }
    }
}
