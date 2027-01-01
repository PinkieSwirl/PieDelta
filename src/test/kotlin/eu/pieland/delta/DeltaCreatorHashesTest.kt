package eu.pieland.delta

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

internal class DeltaCreatorHashesTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `delta creation copies a block with a zero checksum`() {
        val chunkSize = 1 shl 16
        val zeroChecksumBlock = ByteArray(chunkSize) { 0x82.toByte() }
        val expectedTargetContent = zeroChecksumBlock + byteArrayOf(0)
        assertEquals(DeltaCreatorChecksum(), ByteBuffer.wrap(zeroChecksumBlock).computeHash(chunkSize))

        val source = tempDir.resolve("source").createDirectories()
        val target = tempDir.resolve("target").createDirectories()
        source.resolve("file").writeBytes(zeroChecksumBlock)
        target.resolve("file").writeBytes(expectedTargetContent)

        val patch = Delta.create(source, target, tempDir.resolve("patch.zip"), chunkSize, chunkSize * 2)
        val gdiff = patch.inZip().use { zip ->
            val gdiffEntry = generateSequence { zip.nextEntry }.first { it.name == "file.gdiff" }
            assertEquals("file.gdiff", gdiffEntry.name)
            zip.readBytes()
        }

        assertEquals(COPY_USHORT_INT.toByte(), gdiff[5])

        val _ = patch.inZip().use { Delta.patch(it, source) }
        assertContentEquals(expectedTargetContent, source.resolve("file").readBytes())
    }

    @Test
    fun `minimum DeltaCreatorHashes grows for additional hashes`() {
        val hashes = DeltaCreatorHashes(initialSize = 2, loadFactor = 0.5f)

        hashes.putIfAbsent(1, 7)
        hashes.putIfAbsent(2, 11)

        assertEquals(7L, hashes[DeltaCreatorChecksum(1)])
        assertEquals(11L, hashes[DeltaCreatorChecksum(2)])
    }
}
