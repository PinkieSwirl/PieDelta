package eu.pieland.delta

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.Arguments.arguments
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.io.path.*
import kotlin.test.*

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
internal class DeltaPatcherErrorFlowTest {

    @TempDir
    @Suppress("VarCouldBeVal") // No, it currently cannot be val
    private lateinit var tmpdir: Path
    private val existingFile = Path(".gitignore")
    private val existingDir = Path("src")
    private val nonExistingPath = Path("~")

    @Suppress("UnusedPrivateFunction") // False positive, is used by JUnit's @MethodSource
    private fun invalidConfigurations(): List<Arguments> = listOf(
        arguments(
            { deltaPatcher(zipPatch = ZipInputStream(ByteArrayInputStream(byteArrayOf(1)))) },
            "'zipPatch' must be a valid zip",
        ),
        arguments(
            { deltaPatcher(zipPatch = ZipInputStream(inputStream("/diff-corrupted-index.zip"))) },
            "Unexpected index file name: '.xindex_da4b659c-7840-4137-853b-9cd9960e984d', must start with '.index'",
        ),
        arguments({ deltaPatcher(target = existingFile) }, "'target' must be an existing directory"),
        arguments({ deltaPatcher(target = nonExistingPath) }, "'target' must be an existing directory"),
    )

    private fun inputStream(path: String) = javaClass.getResourceAsStream(path)!!

    private fun deltaPatcher(
        zipPatch: ZipInputStream = ZipInputStream(inputStream("/diff.zip")),
        target: Path = existingDir,
    ) = DeltaPatcher(zipPatch, target)

    @ParameterizedTest
    @MethodSource("invalidConfigurations")
    fun `creation of DeltaPatcher fails`(createDeltaPatcher: () -> DeltaPatcher, expectedMessage: String) {
        val exception = assertFailsWith<IllegalArgumentException> { createDeltaPatcher() }
        assertEquals(expectedMessage, exception.message)
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
        diff-corrupted-gdiff.zip    , Unexpected magic bytes or version
        diff-wrong-index-updated.zip, 'Index and zip-stream un-synchronized, index: wrong, zip-stream: updated.gdiff'
        diff-wrong-index-created.zip, 'Index and zip-stream un-synchronized, index: wrong, zip-stream: added'
        """.trimIndent(),
        ignoreLeadingAndTrailingWhitespace = true,
    )
    fun `unexpected magic bytes or version`(path: String, expectedMessage: String) {
        val target = targetPath()
        val patcher = deltaPatcher(zipPatch = ZipInputStream(inputStream("/$path")), target = target)
        val exception = assertFails { patcher.patch() }
        assertEquals(expectedMessage, exception.message)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidMagicBytes")
    fun `invalid GDIFF magic bytes are rejected`(invalidByte: String, magicBytes: ByteArray) {
        val patcher = deltaPatcherWithGdiff(magicBytes, targetPath())
        val exception = assertFailsWith<IllegalArgumentException>("The $invalidByte byte should be validated") {
            patcher.patch()
        }
        assertEquals("Unexpected magic bytes or version", exception.message)
    }

    @Suppress("UnusedPrivateFunction") // False positive, is used by JUnit's @MethodSource
    private fun invalidMagicBytes(): List<Arguments> = listOf(
        arguments("first", intArrayOf(0x00, 0xff, 0xd1, 0xff, 0x04).map(Int::toByte).toByteArray()),
        arguments("second", intArrayOf(0xd1, 0x00, 0xd1, 0xff, 0x04).map(Int::toByte).toByteArray()),
        arguments("third", intArrayOf(0xd1, 0xff, 0x00, 0xff, 0x04).map(Int::toByte).toByteArray()),
        arguments("fourth", intArrayOf(0xd1, 0xff, 0xd1, 0x00, 0x04).map(Int::toByte).toByteArray()),
        arguments("version", intArrayOf(0xd1, 0xff, 0xd1, 0xff, 0x00).map(Int::toByte).toByteArray()),
    )

    @ParameterizedTest(name = "{0}")
    @MethodSource("truncatedGdiffData")
    fun `truncated GDIFF data raises EOFException`(command: String, gdiff: ByteArray) {
        val patcher = deltaPatcherWithGdiff(gdiff, targetPath())

        val exception = assertFailsWith<EOFException>("$command should fail") { patcher.patch() }

        assertEquals("Corrupted read-cmd (remaining/expected): 1/2", exception.message)
    }

    @Suppress("UnusedPrivateFunction") // False positive, is used by JUnit's @MethodSource
    private fun truncatedGdiffData(): List<Arguments> = listOf(
        arguments("inline data", gdiff(2, 0x61)),
        arguments("DATA_USHORT", gdiff(DATA_USHORT, 0x00, 0x02, 0x61)),
        arguments("DATA_INT", gdiff(DATA_INT, 0x00, 0x00, 0x00, 0x02, 0x61)),
    )

    @ParameterizedTest(name = "{0}")
    @MethodSource("gdiffCopiesBeyondSource")
    fun `GDIFF copy beyond source raises EOFException`(command: String, gdiff: ByteArray) {
        val patcher = deltaPatcherWithGdiff(gdiff, targetPath())

        val exception = assertFailsWith<EOFException>("$command should fail") { patcher.patch() }

        assertEquals("Corrupted copy-cmd (offset/length): 2/4", exception.message)
    }

    @Test
    fun `failed created payload leaves deleted files deleted`() {
        val target = tmpdir.resolve("created-atomicity-target").createDirectories()
        val oldFile = target.resolve("deleted").apply { writeText("bar") }
        val oldHash = with(HashAlgorithm.SHA_1) { oldFile.computeHash() }
        val patchBytes = createPatch(
            listOf(
                """{"state":"DELETED","path":"deleted","oldHash":"$oldHash"}""",
                """{"state":"CREATED","path":"created","newHash":"invalid-hash"}""",
            ),
            listOf("created" to "payload".toByteArray()),
        )

        assertFails {
            deltaPatcher(ZipInputStream(ByteArrayInputStream(patchBytes)), target).patch()
        }

        // TODO Currently, the impl is not "atomic" and this test documents this
        assertFalse(oldFile.exists())
        //  assertEquals("bar", oldFile.readText())
    }

    @Test
    fun `invalid update payload leaves deleted files deleted`() {
        val target = tmpdir.resolve("updated-atomicity-target").createDirectories()
        val deletedFile = target.resolve("deleted").apply { writeText("bar") }
        val updatedFile = target.resolve("updated").apply { writeText("baz") }
        val deletedHash = with(HashAlgorithm.SHA_1) { deletedFile.computeHash() }
        val updatedHash = with(HashAlgorithm.SHA_1) { updatedFile.computeHash() }
        val patchBytes = createPatch(
            listOf(
                """{"state":"DELETED","path":"deleted","oldHash":"$deletedHash"}""",
                """{"state":"UPDATED","path":"updated","oldHash":"$updatedHash","newHash":"invalid-hash"}""",
            ),
            listOf("updated.gdiff" to gdiff(DATA_USHORT, 0x00, 0x02, 0x61, 0x62, EOF.toInt())),
        )

        val exception = assertFailsWith<IllegalStateException> {
            deltaPatcher(ZipInputStream(ByteArrayInputStream(patchBytes)), target).patch()
        }
        assertTrue(exception.message!!.startsWith("UPDATED file check failed for new file: "))

        // TODO Currently, the impl is not "atomic" and this test documents this
        assertFalse(deletedFile.exists())
        //  assertEquals("bar", deletedFile.readText())
        //  assertEquals("baz", updatedFile.readText())
    }

    @Test
    fun `long copy command patches updated file`() {
        val target = targetPath()
        val updatedFile = target.resolve("updated")
        val hash = with(HashAlgorithm.SHA_1) { updatedFile.computeHash() }
        val patchBytes = createPatch(
            listOf("""{"state":"UPDATED","path":"updated","oldHash":"$hash","newHash":"$hash"}"""),
            listOf(
                "updated.gdiff" to gdiff(
                    COPY_LONG_INT,
                    0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x03,
                    EOF.toInt(),
                ),
            ),
        )

        val _ = deltaPatcher(ZipInputStream(ByteArrayInputStream(patchBytes)), target).patch()

        assertEquals("baz", updatedFile.readText())
    }

    @Test
    fun `missing updated payload is rejected`() {
        val target = targetPath()
        val hash = with(HashAlgorithm.SHA_1) { target.resolve("updated").computeHash() }
        val patchBytes = createPatch(
            listOf("""{"state":"UPDATED","path":"updated","oldHash":"$hash","newHash":"$hash"}"""),
            emptyList(),
        )

        val exception = assertFailsWith<IllegalStateException> {
            deltaPatcher(ZipInputStream(ByteArrayInputStream(patchBytes)), target).patch()
        }

        assertEquals("Required value was null.", exception.message)
    }

    @Test
    fun `missing created payload is rejected`() {
        val target = tmpdir.resolve("missing-created-target").createDirectories()
        val patchBytes = createPatch(
            listOf("""{"state":"CREATED","path":"created","newHash":""}"""),
            emptyList(),
        )

        val exception = assertFailsWith<IllegalStateException> {
            deltaPatcher(ZipInputStream(ByteArrayInputStream(patchBytes)), target).patch()
        }

        assertEquals("Required value was null.", exception.message)
    }

    @Test
    fun `empty created payload creates empty file`() {
        val target = tmpdir.resolve("empty-created-target").createDirectories()
        val hashSource = target.resolve("hash-source").apply { writeText("") }
        val hash = with(HashAlgorithm.SHA_1) { hashSource.computeHash() }
        val patchBytes = createPatch(
            listOf("""{"state":"CREATED","path":"created","newHash":"$hash"}"""),
            listOf("created" to byteArrayOf()),
        )

        val _ = deltaPatcher(ZipInputStream(ByteArrayInputStream(patchBytes)), target).patch()

        assertEquals("", target.resolve("created").readText())
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `deleting nested file only prunes empty parents`(keepSibling: Boolean) {
        val target = tmpdir.resolve("nested-target-$keepSibling").createDirectories()
        val nested = target.resolve("nested").createDirectories()
        val deletedFile = nested.resolve("deleted").apply { writeText("bar") }
        val sibling = nested.resolve("sibling")
        if (keepSibling) sibling.writeText("keep")
        val oldHash = with(HashAlgorithm.SHA_1) { deletedFile.computeHash() }
        val patchBytes = createPatch(
            listOf("""{"state":"DELETED","path":"nested/deleted","oldHash":"$oldHash"}"""),
            emptyList(),
        )

        val _ = deltaPatcher(ZipInputStream(ByteArrayInputStream(patchBytes)), target).patch()

        assertFalse(deletedFile.exists())
        assertEquals(keepSibling, nested.exists())
        if (keepSibling) assertEquals("keep", sibling.readText())
    }

    @Suppress("UnusedPrivateFunction") // False positive, is used by JUnit's @MethodSource
    private fun gdiffCopiesBeyondSource(): List<Arguments> = listOf(
        arguments("COPY_USHORT_UBYTE", gdiff(COPY_USHORT_UBYTE, 0x00, 0x02, 0x04)),
        arguments("COPY_USHORT_USHORT", gdiff(COPY_USHORT_USHORT, 0x00, 0x02, 0x00, 0x04)),
        arguments("COPY_USHORT_INT", gdiff(COPY_USHORT_INT, 0x00, 0x02, 0x00, 0x00, 0x00, 0x04)),
        arguments("COPY_INT_UBYTE", gdiff(COPY_INT_UBYTE, 0x00, 0x00, 0x00, 0x02, 0x04)),
        arguments("COPY_INT_USHORT", gdiff(COPY_INT_USHORT, 0x00, 0x00, 0x00, 0x02, 0x00, 0x04)),
        arguments("COPY_INT_INT", gdiff(COPY_INT_INT, 0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x00, 0x04)),
        arguments(
            "COPY_LONG_INT",
            gdiff(COPY_LONG_INT, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x00, 0x04),
        ),
    )

    private fun gdiff(vararg command: Int): ByteArray =
        intArrayOf(0xd1, 0xff, 0xd1, 0xff, 0x04, *command).map(Int::toByte).toByteArray()

    private fun deltaPatcherWithGdiff(gdiff: ByteArray, target: Path): DeltaPatcher {
        val oldHash = with(HashAlgorithm.SHA_1) { target.resolve("updated").computeHash() }
        val zipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry(".index"))
                zip.write("""{"state":"UPDATED","path":"updated","oldHash":"$oldHash","newHash":""}""".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("updated.gdiff"))
                zip.write(gdiff)
                zip.closeEntry()
            }
        }.toByteArray()
        return deltaPatcher(zipPatch = ZipInputStream(ByteArrayInputStream(zipBytes)), target = target)
    }

    private fun createPatch(indexEntries: List<String>, payloads: List<Pair<String, ByteArray>>): ByteArray =
        ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry(".index"))
                zip.write(indexEntries.joinToString("\n").toByteArray())
                zip.closeEntry()
                payloads.forEach { [name, bytes] ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }.toByteArray()

    @Suppress("UnusedPrivateFunction") // False positive, is used by JUnit's @MethodSource
    private fun invalidFiles() = listOf(
        arguments(
            { targetPath(createdName = "added", createdContent = "already exists") },
            "CREATED file already exists: added",
        ),
        arguments({ targetPath(deletedName = null) }, "DELETED file doesn't exist: deleted"),
        arguments({ targetPath(deletedName = "wrong") }, "DELETED file doesn't exist: deleted"),
        arguments({ targetPath(deletedContent = null) }, "DELETED file doesn't exist: deleted"),
        arguments({ targetPath(deletedContent = "barx") }, "DELETED file-check failed for old file: deleted"),
        arguments({ targetPath(unchangedName = null) }, "UNCHANGED file does not exists as regular file: unchanged"),
        arguments({ targetPath(unchangedName = "wrong") }, "UNCHANGED file does not exists as regular file: unchanged"),
        arguments({ targetPath(unchangedContent = null) }, "UNCHANGED file does not exists as regular file: unchanged"),
        arguments({ targetPath(unchangedContent = "foox") }, "UNCHANGED file-check failed for file: unchanged"),
        arguments({ targetPath(updatedName = null) }, "UPDATED file doesn't exist: updated"),
        arguments({ targetPath(updatedName = "wrong") }, "UPDATED file doesn't exist: updated"),
        arguments({ targetPath(updatedContent = null) }, "UPDATED file doesn't exist: updated"),
        arguments({ targetPath(updatedContent = "bazx") }, "UPDATED file-check failed for old file: updated"),
    )

    @Suppress("LongParameterList")
    private fun targetPath(
        createdName: String? = null,
        createdContent: String? = null,
        deletedName: String? = "deleted",
        deletedContent: String? = "bar",
        unchangedName: String? = "unchanged",
        unchangedContent: String? = "foo",
        updatedName: String? = "updated",
        updatedContent: String? = "baz",
    ): Path = tmpdir.resolve("target").apply {
        createDirectories()
        createFile(createdName, createdContent)
        createFile(deletedName, deletedContent)
        createFile(unchangedName, unchangedContent)
        createFile(updatedName, updatedContent)
    }

    private fun Path.createFile(name: String?, content: String?) {
        if (name == null) return
        resolve(name).apply { if (content != null) writeText(content) else createDirectories() }
    }

    @ParameterizedTest
    @MethodSource("invalidFiles")
    fun `invalid target path`(targetCreator: () -> Path, expectedMessage: String) {
        val patcher = deltaPatcher(zipPatch = ZipInputStream(inputStream("/diff.zip")), target = targetCreator())
        val exception = assertFailsWith<IllegalStateException> { patcher.patch() }
        assertEquals(expectedMessage, exception.message)
    }
}
