package com.vitallog.health.domain

import com.vitallog.health.data.local.MedicalVaultItemEntity
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class VaultCryptoError {
    EMPTY_PASSWORD,
    INVALID_FORMAT,
    WRONG_PASSWORD_OR_TAMPERED,
    CRYPTO_ERROR
}

sealed class VaultDecryptOutcome {
    data class Success(val plaintextJson: String, val createdAtUtc: String) : VaultDecryptOutcome()
    data class Failure(val error: VaultCryptoError, val detail: String = "") : VaultDecryptOutcome()
}

enum class PassphraseStrength {
    WEAK,
    FAIR,
    STRONG
}

data class ExportDocument(
    val fileName: String,
    val mimeType: String,
    val content: String
)

data class ChainVerificationReport(
    val totalRecords: Int,
    val valid: Boolean,
    val brokenRecordId: Long? = null,
    val chainHeadHashShort: String = ""
)

/**
 * Pure JCA Zero-Cloud Encrypted Medical Vault Engine (`.vitalvault.json`)
 * and SHA-256 Tamper-Evident Clinical Record Hash Chain.
 *
 * - KDF: PBKDF2WithHmacSHA256 (120,000 iterations, 16-byte SecureRandom salt, 256-bit key)
 * - Cipher: AES-256-GCM (12-byte SecureRandom IV, 128-bit auth tag, AAD header binding)
 * - Compression: GZIP with 64 MB decompression zip-bomb safety ceiling
 * - Key material is explicitly zeroed in `finally` blocks
 */
object MedicalVaultCryptoEngine {

    const val VAULT_FORMAT_ID = "VITALLOG_MEDICAL_VAULT_V1"
    const val GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000"
    const val MAX_VAULT_FILE_BYTES = 32 * 1024 * 1024
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_LABEL = "AES-256-GCM"
    private const val COMPRESSION_LABEL = "GZIP"
    private const val DEFAULT_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val LEGACY_AAD_HEADER = "VITALLOG_MEDICAL_VAULT_V1|AES-256-GCM|GZIP"
    private const val FIELD_AAD = "VITALLOG_FIELD_V1|AES-256-GCM"

    private val secureRandom = SecureRandom()
    private val isoFormatter = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    fun evaluatePassphraseStrength(passphrase: String): PassphraseStrength {
        if (passphrase.length < 8) return PassphraseStrength.WEAK
        var classes = 0
        if (passphrase.any { it.isLowerCase() }) classes++
        if (passphrase.any { it.isUpperCase() }) classes++
        if (passphrase.any { it.isDigit() }) classes++
        if (passphrase.any { !it.isLetterOrDigit() }) classes++
        return when {
            passphrase.length >= 12 && classes >= 3 -> PassphraseStrength.STRONG
            passphrase.length >= 16 -> PassphraseStrength.STRONG
            passphrase.length >= 8 && classes >= 2 -> PassphraseStrength.FAIR
            else -> PassphraseStrength.WEAK
        }
    }

    fun isEncryptedVitalVault(rawContent: String): Boolean {
        val trimmed = rawContent.removePrefix("\uFEFF").trimStart()
        if (!trimmed.startsWith("{") || !trimmed.contains(VAULT_FORMAT_ID)) return false
        return runCatching {
            val root = JSONObject(trimmed)
            root.optString("format") == VAULT_FORMAT_ID && root.has("ciphertextB64")
        }.getOrDefault(false)
    }

    /**
     * Reads text from an external SAF [inputStream] with a hard [maxBytes] safety cap (default 32 MB)
     * so oversized or crafted files cannot trigger OutOfMemoryError.
     */
    fun readBoundedVaultText(inputStream: InputStream, maxBytes: Int = MAX_VAULT_FILE_BYTES): String? {
        val out = ByteArrayOutputStream(minOf(65_536, maxBytes))
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = inputStream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toString(StandardCharsets.UTF_8.name()).removePrefix("\uFEFF")
    }

    fun encryptMedicalVault(
        plaintextJson: String,
        passphrase: CharArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): ExportDocument {
        require(passphrase.isNotEmpty()) { "Passphrase must not be empty" }
        val iter = iterations.coerceIn(10_000, 600_000)

        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val keyBytes = deriveKey(passphrase, salt, iter)

        try {
            val createdAtUtc = isoFormatter.format(Instant.now())
            val aadBytes = buildHeaderAad(
                format = VAULT_FORMAT_ID,
                kdf = KDF_ALGORITHM,
                iterations = iter,
                cipher = CIPHER_LABEL,
                compression = COMPRESSION_LABEL,
                createdAtUtc = createdAtUtc
            )
            val compressed = gzipCompress(plaintextJson.toByteArray(StandardCharsets.UTF_8))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(aadBytes)
            val ciphertext = cipher.doFinal(compressed)

            val b64 = Base64.getEncoder()
            val envelope = JSONObject()
                .put("format", VAULT_FORMAT_ID)
                .put("aadVersion", 2)
                .put("kdf", KDF_ALGORITHM)
                .put("iterations", iter)
                .put("cipher", CIPHER_LABEL)
                .put("compression", COMPRESSION_LABEL)
                .put("createdAtUtc", createdAtUtc)
                .put("saltB64", b64.encodeToString(salt))
                .put("ivB64", b64.encodeToString(iv))
                .put("ciphertextB64", b64.encodeToString(ciphertext))

            return ExportDocument(
                fileName = "vitallog_medical_vault_${System.currentTimeMillis() / 1000L}.vitalvault.json",
                mimeType = "application/json",
                content = envelope.toString(2)
            )
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decryptMedicalVault(vaultJson: String, passphrase: CharArray): VaultDecryptOutcome {
        if (passphrase.isEmpty()) {
            return VaultDecryptOutcome.Failure(VaultCryptoError.EMPTY_PASSWORD)
        }
        val root = runCatching { JSONObject(vaultJson.removePrefix("\uFEFF")) }.getOrNull()
            ?: return VaultDecryptOutcome.Failure(VaultCryptoError.INVALID_FORMAT, "Malformed JSON")

        val format = root.optString("format", "")
        if (format != VAULT_FORMAT_ID) {
            return VaultDecryptOutcome.Failure(VaultCryptoError.INVALID_FORMAT, "Unknown vault format")
        }

        val aadVersion = root.optInt("aadVersion", 1)
        val kdf = root.optString("kdf", if (aadVersion >= 2) "" else KDF_ALGORITHM)
        val cipherLabel = root.optString("cipher", if (aadVersion >= 2) "" else CIPHER_LABEL)
        val compression = root.optString("compression", if (aadVersion >= 2) "" else COMPRESSION_LABEL)
        if (kdf != KDF_ALGORITHM || cipherLabel != CIPHER_LABEL || compression != COMPRESSION_LABEL) {
            return VaultDecryptOutcome.Failure(VaultCryptoError.INVALID_FORMAT, "Unsupported vault algorithm header")
        }

        val iterations = root.optInt("iterations", DEFAULT_ITERATIONS)
        if (iterations !in 1_000..1_000_000) {
            return VaultDecryptOutcome.Failure(VaultCryptoError.INVALID_FORMAT, "Invalid KDF iterations")
        }

        val b64 = Base64.getDecoder()
        val salt = runCatching { b64.decode(root.getString("saltB64")) }.getOrNull()
        val iv = runCatching { b64.decode(root.getString("ivB64")) }.getOrNull()
        val ciphertext = runCatching { b64.decode(root.getString("ciphertextB64")) }.getOrNull()
        if (salt == null || salt.size < 8 || iv == null || iv.size != IV_BYTES || ciphertext == null || ciphertext.size < 16) {
            return VaultDecryptOutcome.Failure(VaultCryptoError.INVALID_FORMAT, "Invalid vault payload")
        }

        val createdAtUtc = root.optString("createdAtUtc", "")
        val aadBytes = if (aadVersion >= 2) {
            buildHeaderAad(format, kdf, iterations, cipherLabel, compression, createdAtUtc)
        } else {
            LEGACY_AAD_HEADER.toByteArray(StandardCharsets.UTF_8)
        }

        val keyBytes = deriveKey(passphrase, salt, iterations)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(aadBytes)
            val compressed = cipher.doFinal(ciphertext)
            val plain = gzipDecompress(compressed)
            VaultDecryptOutcome.Success(
                plaintextJson = String(plain, StandardCharsets.UTF_8),
                createdAtUtc = createdAtUtc
            )
        } catch (_: AEADBadTagException) {
            VaultDecryptOutcome.Failure(VaultCryptoError.WRONG_PASSWORD_OR_TAMPERED)
        } catch (e: Exception) {
            VaultDecryptOutcome.Failure(VaultCryptoError.CRYPTO_ERROR, e.message.orEmpty())
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun buildHeaderAad(
        format: String,
        kdf: String,
        iterations: Int,
        cipher: String,
        compression: String,
        createdAtUtc: String
    ): ByteArray = "$format|$kdf|$iterations|$cipher|$compression|$createdAtUtc".toByteArray(StandardCharsets.UTF_8)

    fun isEncryptedField(value: String): Boolean = value.startsWith("v1:") || value.startsWith("ks1:")

    /**
     * Encrypts an individual sensitive medical vault field using AES-256-GCM.
     * Format: `v1:<ivB64>:<ciphertextB64>`.
     */
    fun encryptField(plaintext: String, rawKey256: ByteArray): String {
        require(rawKey256.size == 32) { "AES-256 key must be 32 bytes" }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey256, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(FIELD_AAD.toByteArray(StandardCharsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val b64 = Base64.getEncoder()
        return "v1:${b64.encodeToString(iv)}:${b64.encodeToString(ct)}"
    }

    fun decryptField(encoded: String, rawKey256: ByteArray): String? {
        if (rawKey256.size != 32) return null
        val parts = encoded.split(':')
        if (parts.size != 3 || parts[0] != "v1") return null
        val b64 = Base64.getDecoder()
        val iv = runCatching { b64.decode(parts[1]) }.getOrNull() ?: return null
        val ct = runCatching { b64.decode(parts[2]) }.getOrNull() ?: return null
        if (iv.size != IV_BYTES || ct.size < 16) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(rawKey256, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(FIELD_AAD.toByteArray(StandardCharsets.UTF_8))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    /**
     * Computes deterministic, unambiguous length-prefixed SHA-256 chain hash binding a
     * MedicalVaultItem to its predecessor so pipe characters inside clinical notes cannot collide.
     */
    fun computeVaultRecordHash(item: MedicalVaultItemEntity, previousHash: String): String {
        fun StringBuilder.appendLen(field: String) {
            append(field.length).append(':').append(field).append('|')
        }
        val canonical = buildString {
            append("v2|")
            appendLen(previousHash)
            appendLen(item.recordedAtMs.toString())
            appendLen(item.category.name)
            appendLen(item.title)
            appendLen(item.details)
            appendLen(item.severityOrStatus)
            appendLen(item.issuerOrClinic)
        }
        return sha256Hex(canonical.toByteArray(StandardCharsets.UTF_8))
    }

    /**
     * Verifies the complete SHA-256 tamper-evident chain across medical vault entries in ascending order.
     */
    fun verifyRecordChain(itemsAsc: List<MedicalVaultItemEntity>): ChainVerificationReport {
        if (itemsAsc.isEmpty()) {
            return ChainVerificationReport(totalRecords = 0, valid = true, chainHeadHashShort = GENESIS_HASH.take(12))
        }
        var expectedPrev = GENESIS_HASH
        for (item in itemsAsc) {
            if (item.previousHashSha256 != expectedPrev) {
                return ChainVerificationReport(
                    totalRecords = itemsAsc.size,
                    valid = false,
                    brokenRecordId = item.id,
                    chainHeadHashShort = expectedPrev.take(12)
                )
            }
            val expectedHash = computeVaultRecordHash(item, expectedPrev)
            if (!MessageDigest.isEqual(
                    item.recordHashSha256.toByteArray(StandardCharsets.UTF_8),
                    expectedHash.toByteArray(StandardCharsets.UTF_8)
                )
            ) {
                return ChainVerificationReport(
                    totalRecords = itemsAsc.size,
                    valid = false,
                    brokenRecordId = item.id,
                    chainHeadHashShort = item.recordHashSha256.take(12)
                )
            }
            expectedPrev = expectedHash
        }
        return ChainVerificationReport(
            totalRecords = itemsAsc.size,
            valid = true,
            brokenRecordId = null,
            chainHeadHashShort = expectedPrev.take(12)
        )
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(java.util.Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(KDF_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun gzipCompress(raw: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(raw.size / 3 + 64)
        GZIPOutputStream(bos).use { it.write(raw) }
        return bos.toByteArray()
    }

    private fun gzipDecompress(compressed: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = gis.read(buf)
                if (n <= 0) break
                total += n
                if (total > 64 * 1024 * 1024) throw IllegalStateException("Vault exceeds safety limit")
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }
}
