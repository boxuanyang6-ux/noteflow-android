package com.ayato.notes.ai

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

class AndroidAiSettingsStore(context: Context) : AiSettingsStore {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val secretFile = AtomicFile(File(appContext.noBackupFilesDir, SECRET_FILE_NAME))

    override fun loadConfig(): AiProviderConfig = AiProviderConfig(
        endpoint = preferences.getString(KEY_ENDPOINT, "").orEmpty(),
        model = preferences.getString(KEY_MODEL, "").orEmpty()
    )

    override fun saveConfig(config: AiProviderConfig) {
        require(config.validationError() == null) { config.validationError().orEmpty() }
        preferences.edit()
            .putString(KEY_ENDPOINT, config.endpoint.trim())
            .putString(KEY_MODEL, config.model.trim())
            .apply()
    }

    override fun hasApiKey(): Boolean = secretFile.baseFile.exists()

    override fun loadApiKey(): String? {
        if (!secretFile.baseFile.exists()) return null
        return try {
            val fileLength = secretFile.baseFile.length()
            require(fileLength in (IV_LENGTH + 17).toLong()..MAX_ENCRYPTED_KEY_BYTES.toLong()) {
                "保存的 AI 密钥文件大小无效。"
            }
            val encrypted = FileInputStream(secretFile.baseFile).use { it.readBytes() }
            require(encrypted.size > IV_LENGTH + 16) { "保存的 AI 密钥文件无效。" }
            val iv = encrypted.copyOfRange(0, IV_LENGTH)
            val ciphertext = encrypted.copyOfRange(IV_LENGTH, encrypted.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        } catch (error: Exception) {
            throw IllegalStateException("无法解锁本机保存的 AI 密钥，请重新保存。", error)
        }
    }

    override fun saveApiKey(apiKey: String) {
        val normalized = apiKey.trim()
        require(normalized.isNotEmpty()) { "API 密钥不能为空。" }
        val plaintext = normalized.toByteArray(Charsets.UTF_8)
        require(plaintext.size <= MAX_API_KEY_BYTES) { "API 密钥过长。" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.iv + cipher.doFinal(plaintext)
        var output: FileOutputStream? = null
        try {
            output = secretFile.startWrite()
            output.write(encrypted)
            secretFile.finishWrite(output)
        } catch (error: Exception) {
            output?.let(secretFile::failWrite)
            throw IllegalStateException("无法安全保存 AI 密钥。", error)
        }
    }

    override fun clearApiKey() {
        secretFile.delete()
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFERENCES_NAME = "noteflow_ai_provider"
        const val SECRET_FILE_NAME = "ai_provider_key.enc"
        const val KEY_ENDPOINT = "endpoint"
        const val KEY_MODEL = "model"
        const val KEY_ALIAS = "com.ayato.notes.ai-provider-key.v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
        const val MAX_API_KEY_BYTES = 8 * 1024
        const val MAX_ENCRYPTED_KEY_BYTES = IV_LENGTH + MAX_API_KEY_BYTES + 16
    }
}
