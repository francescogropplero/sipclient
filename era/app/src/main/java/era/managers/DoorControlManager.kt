package era.managers

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import com.burgstaller.okhttp.digest.Credentials as DigestCredentials
import com.burgstaller.okhttp.digest.DigestAuthenticator
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import era.data.model.Contact
import era.utils.AppConstants
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Manager for controlling door locks and switches via HTTP API.
 * Currently supports 2N IP VERSO devices.
 *
 * Responsibilities:
 * - Handles HTTP requests to device APIs
 * - Manages authentication
 * - Provides async methods for switch control
 */
class DoorControlManager(private val context: Context) {
    companion object {
        private const val TAG = "DoorControlManager"
    }

    // To be reviewed
    private fun buildDigestClient(username: String, password: String): OkHttpClient {
        val credentials = DigestCredentials(username, password)
        val digestAuthenticator = DigestAuthenticator(credentials)

        // Insecure TrustManager for debugging self-signed certs
        val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })

        val sslContext = SSLContext.getInstance("SSL")
        sslContext.init(null, trustAllCerts, SecureRandom())

        return OkHttpClient.Builder()
            .authenticator(digestAuthenticator)
            .sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }  // Insecure hostname verifier for debugging
            .readTimeout(5, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Triggers a remote door switch action for a given intercom brand.
     *
     * This function supports multiple intercom brands (e.g., 2N, Akuvox, IPDOOR) and executes
     * an HTTP request to the device's API to perform the switch operation.
     *
     * Responsibilities:
     * - Builds the proper API endpoint URL based on the brand.
     * - Uses Digest authentication for 2N and Akuvox devices.
     * - Uses a simple HTTP GET request for IPDOOR devices (no authentication).
     * - Parses and validates the response body based on brand-specific logic.
     *
     * @param contact The contact containing device credentials, IP/API URL, and switch number.
     * @return A [DoorControlResult] indicating success or failure, with an optional message.
     */
    suspend fun triggerSwitch(contact: Contact): DoorControlResult = withContext(Dispatchers.IO) {
        val brand = contact.brand

        try {
            // Build brand-specific API URL
            val urlString = when (brand) {
                AppConstants.TWO_N_BRAND -> "https://${contact.apiUrl}"
                AppConstants.AKUVOX_BRAND -> "http://${contact.apiUrl}"
                AppConstants.IPDOOR_BRAND -> "http://${contact.apiUrl}"
                AppConstants.HIKVISION_BRAND -> "http://${contact.apiUrl}"
                AppConstants.DOORBIRD_BRAND -> "http://${contact.apiUrl}"
                else -> return@withContext DoorControlResult(false, "Unsupported brand: $brand")
            }

            Log.d(TAG, "Attempting to perform switch action for $brand at $urlString")

            // Build HTTP client
            val client = if (brand == AppConstants.IPDOOR_BRAND) {
                // Plain HTTP client (no auth, used for IPDOOR)
                OkHttpClient.Builder()
                    .readTimeout(5, TimeUnit.SECONDS)
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .build()
            } else {
                // Digest authentication for 2N, Akuvox, DoorBird and Hikvision
                buildDigestClient(contact.apiUsername!!, contact.apiPassword!!)
            }

            // Create HTTP request
            val request = when (brand) {
                AppConstants.HIKVISION_BRAND -> {
                    // Hikvision requires PUT with XML payload
                    val xmlPayload = """
                    <RemoteControlDoor version="2.0" xmlns="http://www.isapi.org/ver20/XMLSchema">
                        <cmd>open</cmd>
                    </RemoteControlDoor>
                """.trimIndent()

                    Request.Builder()
                        .url(urlString)
                        .put(xmlPayload.toRequestBody("application/xml; charset=utf-8".toMediaType()))
                        .build()
                }
                else -> {
                    // GET request for other brands
                    Request.Builder()
                        .url(urlString)
                        .get()
                        .build()
                }
            }

            // Execute HTTP call
            val response: Response = client.newCall(request).execute()
            val responseCode = response.code
            val responseBody = response.body?.string().orEmpty()

            Log.d(TAG, "[$brand] Response code: $responseCode")
            Log.d(TAG, "[$brand] Response body: $responseBody")

            // Handle response according to brand
            if (response.isSuccessful) {
                val success = when (brand.uppercase()) {
                    // 2N returns JSON with "success": true
                    AppConstants.TWO_N_BRAND.uppercase() ->
                        responseBody.contains("success", ignoreCase = true) &&
                                responseBody.contains("true", ignoreCase = true)

                    // Akuvox returns "message":"OK"
                    AppConstants.AKUVOX_BRAND.uppercase() ->
                        responseBody.contains("message", ignoreCase = true) &&
                                responseBody.contains("OK", ignoreCase = true)

                    // IPDOOR returns plain HTML with "OK"
                    AppConstants.IPDOOR_BRAND.uppercase() ->
                        responseBody.trim().contains("OK", ignoreCase = true)

                    // Hikvision returns XML with specific response
                    AppConstants.HIKVISION_BRAND.uppercase() ->
                        responseCode == 200 && // Hikvision returns 200 on success
                        responseBody.trim().contains("<statusString>OK</statusString>", ignoreCase = true)

                    // DoorBird returns "RETURNCODE": "1"
                    AppConstants.DOORBIRD_BRAND.uppercase() ->
                        responseBody.trim().contains("RETURNCODE", ignoreCase = true) &&
                        responseBody.trim().contains("1", ignoreCase = true)

                    else -> false
                }

                if (success)
                    DoorControlResult(true, "$brand switch action performed successfully")
                else
                    DoorControlResult(false, "$brand device returned failure")
            } else {
                // Handle HTTP-level errors
                val errorMessage = response.body?.string() ?: "HTTP $responseCode"
                DoorControlResult(false, "$brand HTTP error: $errorMessage")
            }
        } catch (e: Exception) {
            // Handle network or parsing exceptions
            Log.e(TAG, "Exception performing switch action for $brand", e)
            DoorControlResult(false, "Error: ${e.message}")
        }
    }

}

/**
 * Result of a door control operation.
 *
 * @property success Whether the operation succeeded
 * @property message Optional message with details or error information
 */
data class DoorControlResult(
    val success: Boolean,
    val message: String? = null
)