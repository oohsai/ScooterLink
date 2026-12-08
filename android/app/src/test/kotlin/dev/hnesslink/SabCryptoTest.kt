package dev.hnesslink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.interfaces.RSAPublicKey
import javax.crypto.Cipher

class SabCryptoTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun crcMatchesArcCheckValueAndRoadSyncTable() {
        assertEquals(0xBB3D, SabCrypto.crc16("123456789".toByteArray()))
        assertEquals(49345, SabCrypto.crc16(bytes(1)))
        val crc = SabCrypto.crc16(bytes(3))
        assertArrayEquals(bytes(crc and 0xFF, crc ushr 8), SabCrypto.crc16LE(bytes(3)))
    }

    @Test fun exchangeCommandIsOpcodePlus128ByteModulus() {
        val pair = SabCrypto.makeRsaKey()
        val cmd = SabCrypto.secureExchangeCommand(pair.public)
        assertEquals(129, cmd.size)
        assertEquals(0x02, cmd[0].toInt())
        assertEquals(65537, (pair.public as RSAPublicKey).publicExponent.toInt())
        assertTrue("top bit of the modulus is set", cmd[1].toInt() and 0x80 != 0)
    }

    @Test fun aesKeyRecoveredFromSimulatedBikeAnswer() {
        val pair = SabCrypto.makeRsaKey()
        val key = ByteArray(16) { (it * 7 + 3).toByte() }
        // The bike encrypts [110 bytes padding | 16-byte key | CRC] to our modulus (raw RSA).
        val block = ByteArray(110).also { it[1] = 0x42 } + key + SabCrypto.crc16LE(key)
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding").run { init(Cipher.ENCRYPT_MODE, pair.public); doFinal(block) }
        assertArrayEquals(key, SabCrypto.aesKeyFromExchangeResponse(cipher, pair.private))
    }

    @Test fun badChecksumIsRejected() {
        val pair = SabCrypto.makeRsaKey()
        val key = ByteArray(16) { it.toByte() }
        val block = ByteArray(110) + key + bytes(0, 0)
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding").run { init(Cipher.ENCRYPT_MODE, pair.public); doFinal(block) }
        assertThrows(SabException::class.java) { SabCrypto.aesKeyFromExchangeResponse(cipher, pair.private) }
    }

    @Test fun shortBikeAnswerIsReportedAsRefusal() {
        val pair = SabCrypto.makeRsaKey()
        val e = assertThrows(SabException::class.java) { SabCrypto.aesKeyFromExchangeResponse(bytes(0), pair.private) }
        assertTrue(e.message!!.contains("refused"))
    }

    @Test fun validationCommandAndAnswer() {
        val key = ByteArray(16) { it.toByte() }
        val cmd = SabCrypto.validationCommand(key)
        assertEquals(18, cmd.size)
        assertEquals(1, cmd[0].toInt()); assertEquals(0, cmd[1].toInt())
        val answer = bytes(1, 0) + SabCrypto.aes(true, key, bytes(1, 0x2A, 0, 0, 0), padding = true)
        assertEquals(42L, SabCrypto.checkValidationResponse(answer, key))
        assertThrows(SabException::class.java) { SabCrypto.checkValidationResponse(bytes(0, 0), key) }
    }

    @Test fun validationFailureStatusIsReported() {
        val key = ByteArray(16) { it.toByte() }
        val answer = bytes(1, 0) + SabCrypto.aes(true, key, bytes(2, 0, 0, 0, 0), padding = true)
        assertThrows(SabException::class.java) { SabCrypto.checkValidationResponse(answer, key) }
    }
}
