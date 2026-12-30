package dev.cirrus.port.data

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * WEAPI/EAPI request encryption ported from Cirrus' shared .NET networking layer.
 * Values and transforms intentionally match the upstream implementation.
 */
object NeteaseCrypto {
    private const val BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private const val INNER_AES_KEY = "0CoJUm6Qyw8W8jud"
    private const val IV = "0102030405060708"
    private const val EAPI_KEY = "e82ckenh8dichen8"
    private const val RSA_MODULUS_B64 =
        "4LUJ9iWd+GQtvDVmKQFHffImd+wVK1/2is5hW7e3JRUrOrF6h2rqilqnbS5BdinsTuNB9WE1/M9pUoAQTgMS7L2pJVfJOHARSvbJ0FxPfww2hbeka+4lWTJXXM4QtCTYE8/kh10+ggR7l93vUnQdVGuOKJ3Gk1s+zgRi2woiuOc="
    private val modulus: BigInteger = BigInteger(1, Base64.getDecoder().decode(RSA_MODULUS_B64))
    private val exponent: BigInteger = BigInteger.valueOf(65537)
    private val random = SecureRandom()

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

    private fun aesCbc(data: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(IV.toByteArray()))
        return cipher.doFinal(data)
    }

    private fun aesEcb(data: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(data)
    }

    /** Returns the form fields `params` and `encSecKey` for a WEAPI request. */
    fun weapi(serializedJson: String): Pair<String, String> {
        val inner = aesCbc(serializedJson.toByteArray(Charsets.UTF_8), INNER_AES_KEY.toByteArray())
        val innerBase64 = Base64.getEncoder().encodeToString(inner).toByteArray(Charsets.UTF_8)
        val secretChars = CharArray(16) { BASE62[random.nextInt(62)] }
        val secret = String(secretChars).toByteArray(Charsets.UTF_8)
        val params = Base64.getEncoder().encodeToString(aesCbc(innerBase64, secret))

        val reversed = secret.reversedArray()
        val message = BigInteger(1, reversed)
        val encrypted = message.modPow(exponent, modulus).toString(16).padStart(256, '0')
        return params to encrypted
    }

    /** Returns the `params` form value for an EAPI request. */
    fun eapi(apiUri: String, serializedJson: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest("nobody${apiUri}use${serializedJson}md5forencrypt".toByteArray(Charsets.UTF_8))
            .hex()
        val plain = "$apiUri-36cd479b6b5-$serializedJson-36cd479b6b5-$digest"
        return aesEcb(plain.toByteArray(Charsets.UTF_8), EAPI_KEY.toByteArray()).hex()
    }

    fun uuidToken(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.hex().uppercase()
    }
}
