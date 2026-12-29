package dev.lima.limaboot

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

class Vault(context: Context) {
    // Keep existing encrypted settings readable across in-place upgrades.
    private val preferences = context.getSharedPreferences("estacao", Context.MODE_PRIVATE)
    private val alias = "estacao-v1"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    fun save(config: Map<Role, Access>) {
        val data = JSONObject()
        config.forEach { (role, access) ->
            data.put(role.id, JSONObject().put("url", access.url).put("key", access.key))
        }
        write("config", data)
    }

    @Suppress("UseKtx") // A failed synchronous commit must be reported to the caller.
    fun write(slot: String, data: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.iv + cipher.doFinal(data.toString().toByteArray())
        check(preferences.edit().putString(slot, Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
    }

    @Suppress("UseKtx")
    fun forget(slot: String) = check(preferences.edit().remove(slot).commit())

    fun read(slot: String): JSONObject? {
        val saved = preferences.getString(slot, null) ?: return null
        val bytes = Base64.decode(saved, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12)))
    }

    fun load(): Map<Role, Access> {
        val data = read("config") ?: return emptyMap()
        return Role.entries.associateWith {
            val value = data.optJSONObject(it.id)
            Access(value?.getString("url").orEmpty(), value?.getString("key").orEmpty())
        }.filterValues { it.url.isNotEmpty() }
    }
}
