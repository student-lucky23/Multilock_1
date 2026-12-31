package com.lucky.multilock

import  android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class VaultItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val secretContent: String,
    val timestamp: Long = System.currentTimeMillis()
)

class VaultManager(context: Context, private val profileId: String = "main") {
    private val appContext = context.applicationContext

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            appContext,
            prefFileFor(profileId),
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    companion object {
        private const val PREF_FILE = "secure_multilock_vault_prefs"
        private fun prefFileFor(profileId: String): String =
            if (profileId == "main") PREF_FILE else "${PREF_FILE}_$profileId"
        private const val KEY_VAULT_ITEMS = "vault_items"
    }

    suspend fun getVaultItems(): List<VaultItem> = withContext(Dispatchers.IO) {
        val jsonString = prefs.getString(KEY_VAULT_ITEMS, null) ?: return@withContext emptyList()
        val items = mutableListOf<VaultItem>()
        try {
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                items.add(
                    VaultItem(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        title = obj.optString("title", ""),
                        secretContent = obj.optString("secretContent", ""),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        items.sortedByDescending { it.timestamp }
    }

    suspend fun addVaultItem(title: String, content: String): List<VaultItem> = withContext(Dispatchers.IO) {
        val currentItems = getVaultItems().toMutableList()
        val newItem = VaultItem(title = title, secretContent = content)
        currentItems.add(0, newItem)
        saveItemsInternal(currentItems)
        currentItems
    }

    suspend fun deleteVaultItem(id: String): List<VaultItem> = withContext(Dispatchers.IO) {
        val currentItems = getVaultItems().filter { it.id != id }
        saveItemsInternal(currentItems)
        currentItems
    }

    private fun saveItemsInternal(items: List<VaultItem>) {
        val jsonArray = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("secretContent", item.secretContent)
                put("timestamp", item.timestamp)
            }
            jsonArray.put(obj)
        }
        prefs.edit().putString(KEY_VAULT_ITEMS, jsonArray.toString()).apply()
    }
}
