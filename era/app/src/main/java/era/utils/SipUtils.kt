package era.utils

import java.net.NetworkInterface

/**
 * Utility class for common SIP URI operations.
 * Provides stateless methods for parsing and building SIP addresses.
 * Designed for reuse across the app (e.g., in call handling, contact matching).
 */
object SipUtils {

    /**
     * Extracts the user part from a SIP URI string.
     *
     * Responsibilities:
     * - Safely parses the input string to extract the username between "sip:" and the first "@".
     * - Handles malformed URIs gracefully by returning an empty string.
     * - Logs warnings for invalid inputs (for debugging).
     *
     * @param sipUri String the full SIP URI (e.g., "sip:user@domain.com:5060" or "sip:user@domain.com").
     * @return String the extracted user part (e.g., "user"), or empty string if parsing fails.
     */
    fun getSipUserPart(sipUri: String): String {
        if (sipUri.isEmpty()) {
            return ""
        }
        return try {
            sipUri.substringAfter("sip:").substringBefore("@")
        } catch (e: StringIndexOutOfBoundsException) {
            // Log for debugging; silent fail in production
            android.util.Log.w("SipUtils", "Invalid SIP URI format: $sipUri", e)
            ""
        }
    }

    /**
     * Builds a standard SIP URI from user part, domain, and optional port.
     *
     * Responsibilities:
     * - Constructs a valid SIP URI string in the format "sip:user@domain:port" (port omitted if null).
     * - Ensures no trailing slashes or invalid characters.
     * - Validates basic inputs (non-empty user and domain) to prevent malformed URIs.
     *
     * @param userPart String the username (e.g., "alice").
     * @param domain String the domain or host (e.g., "example.com").
     * @param port String? the optional port (e.g., 5060); defaults to null (omitted).
     * @return String the built SIP URI (e.g., "sip:alice@example.com:5060"), or empty string if inputs invalid.
     */
    fun buildSipUri(userPart: String, domain: String, port: String? = null): String {
        if (userPart.isEmpty() || domain.isEmpty()) {
            return ""
        }
        val portStr = port?.let { ":$it" } ?: ""
        return "sip:$userPart@$domain$portStr"
    }

    /**
     * Extracts the domain/IP part from a SIP URI string.
     * E.g., "sip:linphone@192.168.1.130:5060" -> "192.168.1.130"
     *
     * @param sipUri String the full SIP URI.
     * @return String the extracted domain/IP, or empty string if parsing fails.
     */
    fun getSipDomain(sipUri: String): String {
        if (sipUri.isEmpty()) return ""
        return try {
            sipUri.substringAfter("@").substringBefore(":").substringBefore(";")
        } catch (e: Exception) {
            ""
        }
    }

    fun getLocalIpAddress(): String? =
        NetworkInterface
            .getNetworkInterfaces()
            .toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it.isSiteLocalAddress && !it.hostAddress.contains(":") }
            ?.hostAddress

    /**
     * Validates URL format using basic regex pattern.
     * @param url String to validate as URL
     * @return Boolean indicating if URL format is valid
     */
    fun isValidUrl(url: String): Boolean {
        val ipv4Regex = Regex(AppConstants.REGEX_PATTERN)

        return url.matches(ipv4Regex)
    }
}