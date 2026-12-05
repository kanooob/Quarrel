package fr.galaxie.quarrel.data.identity

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException

import java.security.MessageDigest

object CredentialManagerHelper {

    private const val PREFS_NAME = "quarrel_saved_credentials"
    private const val KEY_HASHES = "saved_secret_hashes"

    private fun secretHash(secret: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(secret.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun isSecretMarkedSaved(context: Context, privateKeySecret: String): Boolean {
        val clean = privateKeySecret.trim()
        if (clean.isBlank()) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getStringSet(KEY_HASHES, emptySet()) ?: emptySet()
        return secretHash(clean) in saved
    }

    private fun markSecretSaved(context: Context, privateKeySecret: String) {
        val clean = privateKeySecret.trim()
        if (clean.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = (prefs.getStringSet(KEY_HASHES, emptySet()) ?: emptySet()).toMutableSet()
        updated.add(secretHash(clean))
        prefs.edit().putStringSet(KEY_HASHES, updated).apply()
    }

    fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    suspend fun savePasswordCredential(
        context: Context,
        username: String,
        privateKeySecret: String
    ): Result<Unit> {
        val activity = findActivity(context)
            ?: return Result.failure(IllegalStateException("Activité indisponible"))
        val cleanId = username.trim().ifBlank { return Result.failure(IllegalArgumentException("Nom d'utilisateur vide")) }
        val cleanSecret = privateKeySecret.trim().ifBlank { return Result.failure(IllegalArgumentException("Clé secrète vide")) }
        return try {
            val manager = CredentialManager.create(activity)
            val request = CreatePasswordRequest(
                id = cleanId,
                password = cleanSecret
            )
            manager.createCredential(activity, request)
            markSecretSaved(context, cleanSecret)
            Result.success(Unit)
        } catch (_: CreateCredentialCancellationException) {
            Result.failure(IllegalStateException("Enregistrement annulé"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun signInWithPasswordCredential(context: Context): Result<Pair<String, String>> {
        val activity = findActivity(context)
            ?: return Result.failure(IllegalStateException("Activité indisponible"))
        return try {
            val manager = CredentialManager.create(activity)
            val request = GetCredentialRequest(
                credentialOptions = listOf(GetPasswordOption())
            )
            val response = manager.getCredential(activity, request)
            val cred = response.credential
            if (cred is PasswordCredential) {
                markSecretSaved(context, cred.password)
                Result.success(cred.id to cred.password)
            } else {
                Result.failure(IllegalStateException("Identifiant incompatible"))
            }
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Connexion annulée"))
        } catch (_: NoCredentialException) {
            Result.failure(IllegalStateException("Aucune clé enregistrée dans le gestionnaire de mots de passe"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
