package com.akashic.records.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore AES-256-GCM 기반 민감 인증정보 보안 저장소 (최종 설계 명세서 11.1, 17장).
 * 평문 저장 및 로그 출력을 금지합니다.
 */
class KeystoreSecretStorage(context: Context) {

    private val secretsDir = File(context.noBackupFilesDir, "secure_secrets").apply { mkdirs() }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun saveSecret(slotKey: String, plainSecret: String): Result<Unit> = runCatching {
        require(slotKey.matches(Regex("^[a-zA-Z0-9._-]+$"))) { "허용되지 않은 시크릿 키 이름입니다." }
        require(plainSecret.isNotBlank()) { "빈 비밀정보는 저장할 수 없습니다." }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainSecret.toByteArray(StandardCharsets.UTF_8))

        val payload = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)

        val targetFile = File(secretsDir, "$slotKey.enc")
        val tempFile = File(secretsDir, "$slotKey.enc.tmp")
        tempFile.writeText(payload, StandardCharsets.UTF_8)
        if (!tempFile.renameTo(targetFile)) {
            targetFile.writeText(payload, StandardCharsets.UTF_8)
            tempFile.delete()
        }
    }

    fun readSecret(slotKey: String): Result<String?> = runCatching {
        require(slotKey.matches(Regex("^[a-zA-Z0-9._-]+$"))) { "허용되지 않은 시크릿 키 이름입니다." }
        val targetFile = File(secretsDir, "$slotKey.enc")
        if (!targetFile.exists()) return@runCatching null

        val parts = targetFile.readText(StandardCharsets.UTF_8).split(":", limit = 2)
        require(parts.size == 2) { "손상된 암호화 페이로드입니다." }

        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    fun deleteSecret(slotKey: String): Boolean {
        if (!slotKey.matches(Regex("^[a-zA-Z0-9._-]+$"))) return false
        val targetFile = File(secretsDir, "$slotKey.enc")
        return !targetFile.exists() || targetFile.delete()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "akashic_records_master_secret_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
