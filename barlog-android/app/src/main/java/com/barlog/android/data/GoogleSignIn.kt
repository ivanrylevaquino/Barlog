package com.barlog.android.data

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.barlog.android.BuildConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Thrown when the user closes the Google sheet; the screen shows nothing for it. */
class SignInCancelled : Exception()

/**
 * Asks Credential Manager for a Google ID token. The audience is the WEB client id, which is what
 * the backend verifies, so /auth/google accepts it exactly like a token from the web app.
 */
suspend fun requestGoogleIdToken(activity: Activity): String {
    val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val credential = try {
        CredentialManager.create(activity).getCredential(activity, request).credential
    } catch (e: GetCredentialCancellationException) {
        throw SignInCancelled()
    } catch (e: NoCredentialException) {
        throw ApiException("No Google account is available. Add one in Settings, or sign in with email.")
    } catch (e: GetCredentialException) {
        throw ApiException("Google sign-in is not available right now (${e.type}). Sign in with email instead.")
    }
    if (credential is CustomCredential &&
        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }
    throw ApiException("Google returned an unexpected credential. Please try again.")
}
