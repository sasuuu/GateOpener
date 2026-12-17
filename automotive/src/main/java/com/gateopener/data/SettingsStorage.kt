package com.gateopener.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.gateopener.model.Device
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
class StoredSettings(
    val connection: Connection? = null,
    val devices: List<Device> = emptyList()
)

interface SettingsStorage {
    val data: Flow<StoredSettings>
    suspend fun save(settings: StoredSettings)
}

/** One application-scoped instance for both the phone and Android Auto. */
class AndroidSettingsStorage internal constructor(
    keyAlias: String,
    scope: CoroutineScope,
    produceFile: () -> File
) : SettingsStorage {
    constructor(context: Context) : this(
        "gateopener.settings.v1",
        CoroutineScope(Dispatchers.IO + SupervisorJob()),
        { File(context.applicationContext.noBackupFilesDir, "settings.datastore") }
    )

    private val store = DataStoreFactory.create(
        serializer = EncryptedSettingsSerializer(keyAlias),
        corruptionHandler = ReplaceFileCorruptionHandler { StoredSettings() },
        scope = scope,
        produceFile = produceFile
    )

    override val data: Flow<StoredSettings> = store.data

    override suspend fun save(settings: StoredSettings) {
        store.updateData { settings }
    }
}

private const val KEYSTORE = "AndroidKeyStore"
private const val CIPHER = "AES/GCM/NoPadding"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

/** Each file is a fresh IV followed by the ciphertext and authentication tag. */
private class EncryptedSettingsSerializer(private val alias: String) : Serializer<StoredSettings> {
    override val defaultValue = StoredSettings()
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun readFrom(input: InputStream): StoredSettings {
        val bytes = input.readBytes()
        if (bytes.size < IV_BYTES + TAG_BITS / 8) {
            throw CorruptionException("Incomplete encrypted settings")
        }
        val key = existingKey() ?: throw CorruptionException("Settings key missing")
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        val plaintext = try {
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        } catch (_: AEADBadTagException) {
            throw CorruptionException("Settings authentication failed")
        }
        return try {
            json.decodeFromString<StoredSettings>(plaintext.decodeToString())
        } catch (_: SerializationException) {
            // JSON parser errors can contain fragments of the decrypted token.
            throw CorruptionException("Malformed settings")
        } finally {
            plaintext.fill(0)
        }
    }

    override suspend fun writeTo(t: StoredSettings, output: OutputStream) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: generateKey())
        check(cipher.iv.size == IV_BYTES)
        val plaintext = json.encodeToString(t).encodeToByteArray()
        try {
            output.write(cipher.iv)
            output.write(cipher.doFinal(plaintext))
        } finally {
            plaintext.fill(0)
        }
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val key = store.getKey(alias, null) as? SecretKey
        // A transient Keystore failure must not trigger replacement of existing credentials.
        if (key == null && store.containsAlias(alias)) throw IOException("Settings key unavailable")
        return key
    }

    private fun generateKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }
}
