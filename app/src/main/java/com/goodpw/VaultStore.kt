package com.goodpw

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Arrays
import javax.crypto.AEADBadTagException

internal class VaultStore(directory: File) {
    private val file = AtomicFile(File(directory, "vault.gpw"))
    private var salt: ByteArray? = null
    private var key: ByteArray? = null
    private var formatMagic = PIN_MAGIC

    class WrongPasswordOrDamagedVault : Exception()

    fun exists(): Boolean = file.baseFile.exists()

    fun usesLegacyPassword(): Boolean {
        val header = ByteArray(PIN_MAGIC.size)
        file.openRead().use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                if (count < 0) break
                offset += count
            }
        }
        return header.contentEquals(LEGACY_MAGIC)
    }

    fun create(password: CharArray) {
        check(!exists()) { "이미 암호 금고가 존재합니다." }
        val newSalt = VaultCrypto.newSalt()
        val newKey = VaultCrypto.deriveKey(password, newSalt)
        try {
            write(newKey, newSalt, encode(emptyList()), PIN_MAGIC)
            salt = newSalt
            key = newKey
            formatMagic = PIN_MAGIC
        } catch (error: Exception) {
            Arrays.fill(newKey, 0)
            throw error
        }
    }

    fun unlock(password: CharArray): List<Credential> {
        val bytes = file.openRead().use { it.readBytes() }
        val headerLength = PIN_MAGIC.size + SALT_LENGTH + NONCE_LENGTH
        val storedMagic = bytes.take(PIN_MAGIC.size).toByteArray()
        require(
            bytes.size > headerLength + TAG_LENGTH_BYTES &&
                (storedMagic.contentEquals(LEGACY_MAGIC) || storedMagic.contentEquals(PIN_MAGIC))
        ) {
            "암호 금고 파일 형식이 올바르지 않습니다."
        }

        val buffer = ByteBuffer.wrap(bytes)
        buffer.position(PIN_MAGIC.size)
        val storedSalt = ByteArray(SALT_LENGTH).also(buffer::get)
        val nonce = ByteArray(NONCE_LENGTH).also(buffer::get)
        val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
        val derivedKey = VaultCrypto.deriveKey(password, storedSalt)
        try {
            val plaintext = try {
                VaultCrypto.decrypt(derivedKey, nonce, ciphertext)
            } catch (_: AEADBadTagException) {
                throw WrongPasswordOrDamagedVault()
            }
            val decoded = try {
                decode(plaintext)
            } finally {
                Arrays.fill(plaintext, 0)
            }
            if (decoded.needsMigration) {
                write(derivedKey, storedSalt, encode(decoded.entries), storedMagic)
            }
            salt = storedSalt
            key = derivedKey
            formatMagic = storedMagic
            return decoded.entries
        } catch (error: Exception) {
            Arrays.fill(derivedKey, 0)
            throw error
        }
    }

    fun save(entries: List<Credential>) {
        val activeKey = checkNotNull(key) { "암호 금고가 잠겨 있습니다." }
        val activeSalt = checkNotNull(salt) { "암호 금고가 잠겨 있습니다." }
        write(activeKey, activeSalt, encode(entries))
    }

    fun changeMasterPin(pin: CharArray, entries: List<Credential>) {
        check(key != null) { "암호 금고가 잠겨 있습니다." }
        require(MasterPin.isValid(pin)) { "마스터 PIN은 숫자 6자리여야 합니다." }
        val newSalt = VaultCrypto.newSalt()
        val newKey = VaultCrypto.deriveKey(pin, newSalt)
        try {
            write(newKey, newSalt, encode(entries), PIN_MAGIC)
            key?.let { Arrays.fill(it, 0) }
            salt = newSalt
            key = newKey
            formatMagic = PIN_MAGIC
        } catch (error: Exception) {
            Arrays.fill(newKey, 0)
            throw error
        }
    }

    fun close() {
        key?.let { Arrays.fill(it, 0) }
        key = null
        salt = null
    }

    private fun write(
        activeKey: ByteArray,
        activeSalt: ByteArray,
        plaintext: ByteArray,
        activeMagic: ByteArray = formatMagic
    ) {
        val encrypted = VaultCrypto.encrypt(activeKey, plaintext)
        val output = ByteBuffer.allocate(activeMagic.size + activeSalt.size + encrypted.nonce.size + encrypted.bytes.size)
            .put(activeMagic)
            .put(activeSalt)
            .put(encrypted.nonce)
            .put(encrypted.bytes)
            .array()
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(output)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (error: Exception) {
            stream?.let(file::failWrite)
            throw error
        } finally {
            Arrays.fill(plaintext, 0)
            Arrays.fill(output, 0)
            Arrays.fill(encrypted.bytes, 0)
        }
    }

    private fun encode(entries: List<Credential>): ByteArray {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("keyword", entry.keyword)
                    .put("id", entry.id)
                    .put("primaryKey", entry.primaryKey)
                    .put("password", entry.password)
                    .put("notes", entry.notes)
            )
        }
        return array.toString().toByteArray(StandardCharsets.UTF_8)
    }

    private data class DecodedEntries(
        val entries: List<Credential>,
        val needsMigration: Boolean
    )

    private fun decode(plaintext: ByteArray): DecodedEntries {
        val array = JSONArray(String(plaintext, StandardCharsets.UTF_8))
        var needsMigration = false
        val seenPrimaryKeys = mutableSetOf<String>()
        val entries = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val primaryKey = CredentialIds.assign(item.optString("primaryKey"), seenPrimaryKeys)
            if (primaryKey.generated) needsMigration = true
            val notes = when {
                item.has("notes") -> item.getString("notes")
                item.has("memo") -> {
                    needsMigration = true
                    item.getString("memo")
                }
                else -> {
                    needsMigration = true
                    ""
                }
            }
            Credential(
                keyword = item.getString("keyword"),
                id = item.optString("id"),
                password = item.getString("password"),
                notes = notes,
                primaryKey = primaryKey.id
            )
        }
        return DecodedEntries(entries, needsMigration)
    }

    private companion object {
        val LEGACY_MAGIC = "GOODPW01".toByteArray(StandardCharsets.US_ASCII)
        val PIN_MAGIC = "GOODPIN1".toByteArray(StandardCharsets.US_ASCII)
        const val SALT_LENGTH = 16
        const val NONCE_LENGTH = 12
        const val TAG_LENGTH_BYTES = 16
    }
}
