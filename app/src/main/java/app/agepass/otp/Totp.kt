package app.agepass.otp

import java.net.URLDecoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** RFC 6238 TOTP from an `otpauth://totp/...` URI. */
data class Totp(val secret: ByteArray, val digits: Int = 6, val period: Int = 30, val algorithm: String = "SHA1") {

  fun code(epochSeconds: Long): String {
    val counter = epochSeconds / period
    val mac = Mac.getInstance("Hmac$algorithm")
    mac.init(SecretKeySpec(secret, "RAW"))
    val h = mac.doFinal(ByteArray(8) { i -> (counter ushr (56 - 8 * i)).toByte() })
    val o = h.last().toInt() and 0x0f
    val bin = ((h[o].toInt() and 0x7f) shl 24) or ((h[o + 1].toInt() and 0xff) shl 16) or
      ((h[o + 2].toInt() and 0xff) shl 8) or (h[o + 3].toInt() and 0xff)
    var mod = 1
    repeat(digits) { mod *= 10 }
    return (bin % mod).toString().padStart(digits, '0')
  }

  fun secondsLeft(epochSeconds: Long): Int = (period - (epochSeconds % period)).toInt()

  companion object {
    fun parse(uri: String): Totp? = runCatching {
      if (!uri.lowercase().startsWith("otpauth://totp/")) return null
      val params = uri.substringAfter('?', "").split('&').filter { '=' in it }.associate {
        it.substringBefore('=').lowercase() to URLDecoder.decode(it.substringAfter('='), "UTF-8")
      }
      fromParams(params["secret"] ?: return null, params["digits"], params["period"], params["algorithm"])
    }.getOrNull()

    fun fromParams(secret: String, digits: String?, period: String?, algorithm: String?) = Totp(
      secret = base32Decode(secret),
      digits = digits?.toIntOrNull() ?: 6,
      period = period?.toIntOrNull()?.takeIf { it > 0 } ?: 30,
      algorithm = when (algorithm?.uppercase()) { "SHA256" -> "SHA256"; "SHA512" -> "SHA512"; else -> "SHA1" },
    )

    fun base32Decode(s: String): ByteArray {
      val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
      val clean = s.uppercase().filter { it != '=' && !it.isWhitespace() && it != '-' }
      val out = java.io.ByteArrayOutputStream()
      var buffer = 0
      var bits = 0
      for (c in clean) {
        val v = alphabet.indexOf(c)
        require(v >= 0) { "Invalid base32" }
        buffer = (buffer shl 5) or v
        bits += 5
        if (bits >= 8) {
          out.write((buffer shr (bits - 8)) and 0xff)
          bits -= 8
        }
      }
      return out.toByteArray()
    }
  }
}
