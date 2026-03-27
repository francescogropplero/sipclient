package era.utils

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Utility for AES encryption/decryption using Android KeyStore.
 * Uses AES/GCM/NoPadding for PINs.
 *
 * Responsibilities:
 * - Manages persistent AES key in Android KeyStore (hardware-backed if available)
 * - Encrypts/decrypts strings using AES-256-GCM with random IV per encryption
 * - IV is prepended to ciphertext for decryption
 * - Returns empty string on encryption/decryption errors (logged for debugging)
 */
object EncryptionUtils {
    private const val KEY_ALIAS = "technician_pin_key"
    private const val TRANSFORMATION = "${KeyProperties.KEY_ALGORITHM_AES}/${KeyProperties.BLOCK_MODE_GCM}/${KeyProperties.ENCRYPTION_PADDING_NONE}"
    private const val GCM_IV_LENGTH = 12 // Standard for GCM (96 bits)
    private const val GCM_TAG_LENGTH = 128 // Authentication tag length in bits

    /**
     * Encrypts a string using AES/GCM.
     *
     * Responsibilities:
     * - Retrieves or creates the encryption key from KeyStore
     * - Generates a random 12-byte IV for GCM mode
     * - Encrypts plaintext using AES-GCM
     * - Prepends IV to ciphertext (IV is not secret, needed for decryption)
     * - Returns Base64-encoded result (IV + ciphertext + auth tag)
     * - Returns empty string on error (logs exception)
     *
     * @param plainText String to encrypt (e.g., "12345678")
     * @return String Base64-encoded encrypted data, or empty string on error
     */
    fun encrypt(plainText: String): String {
        return try {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)

            // Generate random IV for this encryption
            val iv = ByteArray(GCM_IV_LENGTH).apply {
                SecureRandom().nextBytes(this)
            }

            val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.ENCRYPT_MODE, key, gcmSpec)

            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

            // Combine IV + ciphertext (IV needed for decryption)
            val combined = iv + cipherText

            val result = Base64.getEncoder().encodeToString(combined)

            Log.d("EncryptionUtils", "Encrypted successfully (result length: ${result.length})")

            result
        } catch (e: Exception) {
            Log.e("EncryptionUtils", "Encryption failed", e)
            "" // Return empty on error
        }
    }

    /**
     * Decrypts a Base64-encoded encrypted string using AES/GCM.
     *
     * Responsibilities:
     * - Retrieves the encryption key from KeyStore
     * - Decodes Base64 input
     * - Extracts IV from first 12 bytes
     * - Decrypts remaining bytes using AES-GCM with extracted IV
     * - Verifies authentication tag (GCM authenticated encryption)
     * - Returns plaintext or empty string on error
     *
     * @param encryptedText String Base64-encoded (IV + ciphertext + tag)
     * @return String decrypted plaintext, or empty string on error
     */
    fun decrypt(encryptedText: String): String {
        return try {
            if (encryptedText.isEmpty()) {
                Log.w("EncryptionUtils", "Decrypt called with empty input")
                return ""
            }

            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)

            val decoded = Base64.getDecoder().decode(encryptedText)

            if (decoded.size < GCM_IV_LENGTH) {
                Log.e("EncryptionUtils", "Invalid encrypted data: too short (${decoded.size} bytes)")
                return ""
            }

            // Extract IV from first 12 bytes
            val iv = decoded.copyOfRange(0, GCM_IV_LENGTH)
            val cipherText = decoded.copyOfRange(GCM_IV_LENGTH, decoded.size)

            val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.DECRYPT_MODE, key, gcmSpec)

            val plainBytes = cipher.doFinal(cipherText)
            val result = String(plainBytes, Charsets.UTF_8)

            Log.d("EncryptionUtils", "Decrypted successfully (plaintext length: ${result.length})")

            result
        } catch (e: Exception) {
            Log.e("EncryptionUtils", "Decryption failed: ${e.javaClass.simpleName} - ${e.message}")
            "" // Return empty on error (includes auth tag mismatch, wrong key, etc.)
        }
    }

    /**
     * Gets or creates the AES key in Android KeyStore.
     *
     * Responsibilities:
     * - Checks if key exists in KeyStore (persistent storage)
     * - If exists: retrieves and returns existing key (CRITICAL for consistency)
     * - If not exists: generates new 256-bit AES key with GCM support
     * - Key is hardware-backed if device supports it (TEE/Secure Element)
     * - Allows custom IV (randomizedEncryption=false) for explicit IV control
     * - Logs key creation/retrieval for debugging
     *
     * Note: Key persists across app restarts. Do NOT delete unless migrating.
     *
     * @return SecretKey the AES-256 key for encryption/decryption
     */
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

        // Check if key already exists
        if (keyStore.containsAlias(KEY_ALIAS)) {
            Log.d("EncryptionUtils", "Using existing key from KeyStore")
            val entry = keyStore.getEntry(KEY_ALIAS, null) as KeyStore.SecretKeyEntry
            return entry.secretKey
        }

        // Key doesn't exist, create new one
        Log.i("EncryptionUtils", "Creating new AES key in KeyStore")

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )

        val keyGenParameterSpec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256) // AES-256 (explicit, though default)
            .setRandomizedEncryptionRequired(false) // Allow custom IV (we generate random IV manually)
            .build()

        keyGenerator.init(keyGenParameterSpec)
        val key = keyGenerator.generateKey()

        Log.i("EncryptionUtils", "New AES key created successfully")

        return key
    }
}