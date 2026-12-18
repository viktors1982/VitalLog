package com.vitallog.health.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.vitallog.health.domain.MedicalVaultCryptoEngine
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Transparent at-rest AES-256-GCM field cipher for Medical Vault rows stored in Room SQLite.
 */
interface VaultFieldCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(stored: String): String
    fun encryptItem(item: MedicalVaultItemEntity): MedicalVaultItemEntity = item.copy(
        title = encrypt(item.title),
        details = encrypt(item.details),
        severityOrStatus = encrypt(item.severityOrStatus),
        issuerOrClinic = encrypt(item.issuerOrClinic)
    )
    fun decryptItem(item: MedicalVaultItemEntity): MedicalVaultItemEntity = item.copy(
        title = decrypt(item.title),
        details = decrypt(item.details),
        severityOrStatus = decrypt(item.severityOrStatus),
        issuerOrClinic = decrypt(item.issuerOrClinic)
    )
}

/**
 * Hardware-backed Android Keystore AES-256-GCM cipher for encrypting Medical Vault fields at rest.
 * The AES-256 key never leaves the Android TEE/Keystore. Legacy unencrypted strings without a cipher
 * prefix pass through cleanly on decrypt so upgrades never lose access to existing notes.
 */
class AndroidKeyStoreVaultFieldCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : VaultFieldCipher {

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "vitallog_medical_vault_aes256_v1"
        private const val PREFIX = "ks1:"
        private const val AAD = "VITALLOG_AT_REST_V1|AES-256-GCM"
        private const val GCM_TAG_BITS = 128
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(keyAlias, null) as? SecretKey) ?: run {
            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }
    }.getOrNull()

    override fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        if (plaintext.startsWith(PREFIX)) return plaintext
        val key = getOrCreateKey() ?: return plaintext
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
            val iv = cipher.iv
            val ct = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
            val b64 = Base64.getEncoder()
            "$PREFIX${b64.encodeToString(iv)}:${b64.encodeToString(ct)}"
        }.getOrDefault(plaintext)
    }

    override fun decrypt(stored: String): String {
        if (!stored.startsWith(PREFIX)) return stored
        val parts = stored.split(':')
        if (parts.size != 3 || parts[0] != "ks1") return stored
        val key = getOrCreateKey() ?: return stored
        return runCatching {
            val b64 = Base64.getDecoder()
            val iv = b64.decode(parts[1])
            val ct = b64.decode(parts[2])
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        }.getOrDefault(stored)
    }
}

/**
 * Pure JCA AES-256-GCM field cipher backed by a 32-byte key (used in deterministic JVM tests
 * and environments without AndroidKeyStore).
 */
class RawKeyVaultFieldCipher(private val rawKey256: ByteArray) : VaultFieldCipher {
    init {
        require(rawKey256.size == 32) { "AES-256 key must be 32 bytes" }
    }

    override fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty() || plaintext.startsWith("v1:")) return plaintext
        return MedicalVaultCryptoEngine.encryptField(plaintext, rawKey256)
    }

    override fun decrypt(stored: String): String {
        if (!stored.startsWith("v1:")) return stored
        return MedicalVaultCryptoEngine.decryptField(stored, rawKey256) ?: stored
    }
}
