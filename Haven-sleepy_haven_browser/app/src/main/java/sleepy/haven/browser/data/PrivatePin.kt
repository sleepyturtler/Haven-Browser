package sleepy.haven.browser.data

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The app's own PIN for private pages. It is used when the phone has no
 * screen lock to ask for. Only a salted hash is kept, never the PIN itself.
 */
object PrivatePin {
    private const val PREFS = "haven_private_pin"
    private const val KEY_SALT = "salt"
    private const val KEY_HASH = "hash"

    /** The shortest PIN that can be saved. */
    const val MIN_LENGTH = 4

    /** The longest PIN the dialog accepts. */
    const val MAX_LENGTH = 12

    fun isSet(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_HASH, null) != null

    fun set(context: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SALT, salt.toHex())
            .putString(KEY_HASH, hash(salt, pin).toHex())
            .apply()
    }

    fun check(context: Context, pin: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val salt = prefs.getString(KEY_SALT, null)?.hexToBytes() ?: return false
        val expected = prefs.getString(KEY_HASH, null)?.hexToBytes() ?: return false
        return MessageDigest.isEqual(expected, hash(salt, pin))
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun hash(salt: ByteArray, pin: String): ByteArray =
        MessageDigest.getInstance("SHA-256").apply {
            update(salt)
            update(pin.toByteArray(Charsets.UTF_8))
        }.digest()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
