package dev.hnesslink

import java.security.GeneralSecurityException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.RSAPublicKey
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class SabException(message: String) : Exception(message)

/**
 * The RoadSync key exchange: the phone sends an RSA-1024 modulus, the bike answers with a
 * 16-byte AES key encrypted to it, and every later connection proves the key with an AES-ECB
 * message. Ported from the iOS SABCrypto.swift (PCX-confirmed).
 */
object SabCrypto {
    // CRC-16/ARC: reflected polynomial 0xA001, init 0, written little-endian.
    private val crcTable = IntArray(256) { byte ->
        var crc = byte
        repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        crc
    }

    fun crc16(data: ByteArray): Int {
        var crc = 0
        for (b in data) crc = crcTable[(crc xor (b.toInt() and 0xFF)) and 0xFF] xor (crc ushr 8)
        return crc and 0xFFFF
    }

    fun crc16LE(data: ByteArray): ByteArray {
        val crc = crc16(data)
        return byteArrayOf((crc and 0xFF).toByte(), (crc ushr 8).toByte())
    }

    fun makeRsaKey(): KeyPair {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(1024)
        return generator.generateKeyPair()
    }

    /** Big-endian modulus without a leading zero byte (128 bytes for RSA-1024). */
    fun modulus(publicKey: PublicKey): ByteArray {
        val bytes = (publicKey as? RSAPublicKey ?: throw SabException("not an RSA public key")).modulus.toByteArray()
        val start = bytes.indexOfFirst { it.toInt() != 0 }.coerceAtLeast(0)
        return bytes.copyOfRange(start, bytes.size)
    }

    fun secureExchangeCommand(publicKey: PublicKey): ByteArray =
        byteArrayOf(Sab.Security.SECURE_EXCHANGE.toByte()) + modulus(publicKey)

    /** Decrypts the DataSource answer: 110 bytes padding, 16 bytes AES key, 2 bytes CRC. */
    fun aesKeyFromExchangeResponse(response: ByteArray, privateKey: PrivateKey): ByteArray {
        if (response.size <= 1) throw SabException("bike refused the key exchange (${response.hex()})")
        val plain = try {
            Cipher.getInstance("RSA/ECB/NoPadding").run {
                init(Cipher.DECRYPT_MODE, privateKey)
                doFinal(response)
            }
        } catch (e: GeneralSecurityException) {
            throw SabException("RSA decrypt failed: ${e.message}")
        }
        // Raw RSA output can drop leading zero bytes depending on the provider: restore them.
        val block = if (plain.size < 128) ByteArray(128 - plain.size) + plain else plain
        if (block.size != 128) throw SabException("RSA block has an unexpected size (${block.size} bytes)")
        val key = block.copyOfRange(110, 126)
        val crc = block.copyOfRange(126, 128)
        if (!crc16LE(key).contentEquals(crc)) {
            throw SabException("key checksum mismatch: computed ${crc16LE(key).hex()}, received ${crc.hex()}")
        }
        return key
    }

    fun validationCommand(key: ByteArray): ByteArray {
        val v = Sab.Security.VALIDATION.toByte()
        val plain = byteArrayOf(v) + crc16LE(byteArrayOf(v))
        return byteArrayOf(0x01, 0x00) + aes(true, key, plain, padding = true)
    }

    /** Returns the bike's increment ID on success. */
    fun checkValidationResponse(response: ByteArray, key: ByteArray): Long {
        if (response.size <= 2) throw SabException("bike rejected the key (${response.hex()})")
        val body = response.copyOfRange(2, response.size)
        val plain = try {
            aes(false, key, body, padding = true)
        } catch (e: GeneralSecurityException) {
            try { aes(false, key, body, padding = false) } catch (e2: GeneralSecurityException) {
                throw SabException("could not decrypt the validation answer: ${e2.message}")
            }
        }
        if (plain.size < 5 || plain[0].toInt() != 1) {
            throw SabException("validation failed, status ${plain.firstOrNull()?.toInt() ?: "none"}")
        }
        return (plain[1].toLong() and 0xFF) or
            ((plain[2].toLong() and 0xFF) shl 8) or
            ((plain[3].toLong() and 0xFF) shl 16) or
            ((plain[4].toLong() and 0xFF) shl 24)
    }

    fun aes(encrypt: Boolean, key: ByteArray, data: ByteArray, padding: Boolean): ByteArray {
        val cipher = Cipher.getInstance(if (padding) "AES/ECB/PKCS5Padding" else "AES/ECB/NoPadding")
        cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(data)
    }
}
