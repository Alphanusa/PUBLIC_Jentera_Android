package io.github.alphanusa.jentera

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import io.github.alphanusa.jentera.core.LoginAttempt
import io.github.alphanusa.jentera.core.Me
import io.github.alphanusa.jentera.core.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One Jentera server, as one user. Its data never mixes with that of another workspace. */
@Serializable
data class Workspace(
    val address: String,
    val name: String,
    val me: Me,
    /** Null once the login has ended, so the user can sign in again at the same address. */
    val token: String?,
    val id: String = UUID.randomUUID().toString(),
    /** The subscription at the backend, null while this phone gets no notifications. */
    val push: String? = null,
)

/** A login that is open in the browser. Kept on disk, because Android may stop the app meanwhile. */
@Serializable
data class PendingLogin(val address: String, val name: String, val attempt: LoginAttempt)

@Serializable
data class Saved(
    val workspaces: List<Workspace> = emptyList(),
    val active: String? = null,
    val pending: PendingLogin? = null,
    /** Good news waits until the user looks, unless they ask for it. */
    val pushKinds: Set<String> = pushKinds().keys - "agent_done",
    /** Whether the app asked to turn on notifications. It asks once; the settings offer it later. */
    val askedToNotify: Boolean = false,
) {
    fun find(id: String?) = workspaces.find { it.id == id }
    fun with(workspace: Workspace) = copy(workspaces = workspaces.map { if (it.id == workspace.id) workspace else it })
}

/** What the app remembers, encrypted with a key that never leaves the phone's keystore. */
class Store(context: Context) {
    private val preferences = context.getSharedPreferences("jentera", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(load())
    val state: StateFlow<Saved> = current

    @Synchronized
    fun update(change: (Saved) -> Saved) {
        val next = change(current.value)
        if (next == current.value) return
        preferences.edit(commit = true) { putString("saved", seal(json.encodeToString(next))) }
        current.value = next
    }

    private fun load(): Saved {
        val sealed = preferences.getString("saved", null) ?: return Saved()
        return try {
            json.decodeFromString(open(sealed))
        } catch (e: GeneralSecurityException) {
            // The keystore lost its key, for example after a restore. Signing in again fixes that.
            Log.w("Jentera", "Stored logins cannot be read", e)
            Saved()
        }
    }

    private fun key(): SecretKey {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keystore.getKey("store", null) as SecretKey?)?.let { return it }
        val spec = KeyGenParameterSpec.Builder("store", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun seal(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.encodeToByteArray()), Base64.NO_WRAP)
    }

    private fun open(sealed: String): String {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }
}
