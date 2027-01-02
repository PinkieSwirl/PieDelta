package eu.pieland.delta

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import kotlin.io.path.*
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

internal class DeltaHappyFlowDifferentSourceAndTargetFileSystemsTest {

    private val unixRoot = FS.UNIX.createFileSystem().getPath("unixRoot")
    private val unixSource = unixRoot.resolve("source").createDirectories()
    private val unixTarget = unixRoot.resolve("target").createDirectories()

    private val osxRoot = FS.OSX.createFileSystem().getPath("osxRoot")
    private val osxSource = osxRoot.resolve("source").createDirectories()
    private val osxTarget = osxRoot.resolve("target").createDirectories()

    private val winRoot = FS.WIN.createFileSystem().getPath("winRoot")
    private val winSource = winRoot.resolve("source").createDirectories()
    private val winTarget = winRoot.resolve("target").createDirectories()

    @ParameterizedTest
    @CsvSource(
        textBlock = """
        CREATE_FS, PATCH_FS, OLD, NEW
        UNIX     , UNIX    , a.0, a.0
        UNIX     , OSX     , a.0, a.0
        UNIX     , WIN     , a.0, a.0
        
        UNIX     , UNIX    , a.0, A.0
        UNIX     , OSX     , a.0, A.0
        UNIX     , WIN     , a.0, A.0
        
        UNIX     , UNIX    , A.0, a.0
        UNIX     , OSX     , A.0, a.0
        UNIX     , WIN     , A.0, a.0
        
        OSX      , UNIX    , a.0, A.0
        OSX      , OSX     , a.0, A.0
        OSX      , WIN     , a.0, A.0
        
        OSX      , UNIX    , A.0, a.0
        OSX      , OSX     , A.0, a.0
        OSX      , WIN     , A.0, a.0
        
        WIN      , UNIX    , a.0, A.0
        WIN      , OSX     , a.0, A.0
        WIN      , WIN     , a.0, A.0
        
        WIN      , UNIX    , A.0, a.0
        WIN      , OSX     , A.0, a.0
        WIN      , WIN     , A.0, a.0
        """.trimIndent(),
        ignoreLeadingAndTrailingWhitespace = true,
        useHeadersInDisplayName = true,
        delimiter = ',',
    )
    fun `test DeltaCreator#addCopy with case-colliding filenames`(
        createFs: FS,
        patchFs: FS,
        oldName: String,
        newName: String,
    ) {
        (val createRoot = first, val createSource = second, val createTarget = third) = when (createFs) {
            UNIX -> Triple(unixRoot, unixSource, unixTarget)
            OSX -> Triple(osxRoot, osxSource, osxTarget)
            WIN -> Triple(winRoot, winSource, winTarget)
        }
        // setup
        createSource.resolve(oldName).newBufferedWriter().use { writer ->
            writer.append("old")
        }
        createTarget.resolve(newName).newBufferedWriter().use { writer ->
            writer.append("updated")
        }
        val expected = createTarget.toComparableMap()
        assertNotEquals(expected, createSource.toComparableMap())

        // act
        val patch = Delta.create(createSource, createTarget, createRoot.resolve("patch-temp.zip"), 4).readBytes()

        (val patchRoot = first, val patchSource = second) = when (patchFs) {
            UNIX -> Pair(unixRoot, unixSource)
            OSX -> Pair(osxRoot, osxSource)
            WIN -> Pair(winRoot, winSource)
        }
        val patchZip = patchRoot.resolve("patch.zip")
        patchZip.createParentDirectories()
        patchZip.createFile()
        patchZip.writeBytes(patch)

        patchSource.resolve(oldName).newBufferedWriter().use { writer ->
            writer.append("old")
        }

        val _ = patchRoot.resolve("patch.zip").inZip().use { Delta.patch(it, patchSource) }

        // assert
        assertEquals(expected, patchSource.toComparableMap())
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
        CREATE_FS, PATCH_FS, FIRST_PATH, SECOND_PATH, PASS
        UNIX     , UNIX    , a/a.0     , A/a.0      , true
        UNIX     , OSX     , a/a.0     , A/a.0      , false
        UNIX     , WIN     , a/a.0     , A/a.0      , false
        OSX      , UNIX    , a/a.0     , A/a.0      , true
        OSX      , OSX     , a/a.0     , A/a.0      , true
        OSX      , WIN     , a/a.0     , A/a.0      , true
        WIN      , UNIX    , a/a.0     , A/a.0      , true
        WIN      , OSX     , a/a.0     , A/a.0      , true
        WIN      , WIN     , a/a.0     , A/a.0      , true

        UNIX     , UNIX    , a/a.0     , A/A.0      , true
        UNIX     , OSX     , a/a.0     , A/A.0      , false
        UNIX     , WIN     , a/a.0     , A/A.0      , false
        OSX      , UNIX    , a/a.0     , A/A.0      , true
        OSX      , OSX     , a/a.0     , A/A.0      , true
        OSX      , WIN     , a/a.0     , A/A.0      , true
        WIN      , UNIX    , a/a.0     , A/A.0      , true
        WIN      , OSX     , a/a.0     , A/A.0      , true
        WIN      , WIN     , a/a.0     , A/A.0      , true

        UNIX     , UNIX    , a/A.0     , A/a.0      , true
        UNIX     , OSX     , a/A.0     , A/a.0      , false
        UNIX     , WIN     , a/A.0     , A/a.0      , false
        OSX      , UNIX    , a/A.0     , A/a.0      , true
        OSX      , OSX     , a/A.0     , A/a.0      , true
        OSX      , WIN     , a/A.0     , A/a.0      , true
        WIN      , UNIX    , a/A.0     , A/a.0      , true
        WIN      , OSX     , a/A.0     , A/a.0      , true
        WIN      , WIN     , a/A.0     , A/a.0      , true

        UNIX     , UNIX    , a/A.0     , A/A.0      , true
        UNIX     , OSX     , a/A.0     , A/A.0      , false
        UNIX     , WIN     , a/A.0     , A/A.0      , false
        OSX      , UNIX    , a/A.0     , A/A.0      , true
        OSX      , OSX     , a/A.0     , A/A.0      , true
        OSX      , WIN     , a/A.0     , A/A.0      , true
        WIN      , UNIX    , a/A.0     , A/A.0      , true
        WIN      , OSX     , a/A.0     , A/A.0      , true
        WIN      , WIN     , a/A.0     , A/A.0      , true
        """.trimIndent(),
        ignoreLeadingAndTrailingWhitespace = true,
        useHeadersInDisplayName = true,
        delimiter = ',',
    )
    fun `test DeltaPatcher#patch with case-colliding directories`(
        createFs: FS,
        patchFs: FS,
        firstPath: String,
        secondPath: String,
        pass: Boolean,
    ) {
        (val createRoot = first, val createSource = second, val createTarget = third) = when (createFs) {
            UNIX -> Triple(unixRoot, unixSource, unixTarget)
            OSX -> Triple(osxRoot, osxSource, osxTarget)
            WIN -> Triple(winRoot, winSource, winTarget)
        }
        val firstTargetFile = createTarget.resolve(firstPath).apply { createParentDirectories() }
        val secondTargetFile = createTarget.resolve(secondPath).apply { createParentDirectories() }
        firstTargetFile.writeText("first")
        secondTargetFile.writeText("second")
        val pathsAlias = createFs != UNIX
        assertEquals(pathsAlias, Files.isSameFile(firstTargetFile, secondTargetFile))
        assertEquals(pathsAlias, Files.isSameFile(firstTargetFile.parent, secondTargetFile.parent))

        val expected = createTarget.toComparableMap()
        val patch = Delta.create(createSource, createTarget, createRoot.resolve("patch.zip"), 4).readBytes()

        (val patchRoot = first, val patchSource = second) = when (patchFs) {
            UNIX -> Pair(unixRoot, unixSource)
            OSX -> Pair(osxRoot, osxSource)
            WIN -> Pair(winRoot, winSource)
        }
        val patchZip = patchRoot.resolve("patch.zip")
        patchZip.writeBytes(patch)
        if (pass) {
            patchZip.inZip().use { val _ = Delta.patch(it, patchSource) }
            assertEquals(expected, patchSource.toComparableMap())
        } else {
            val exception = assertFailsWith<IllegalStateException> {
                patchZip.inZip().use { val _ = Delta.patch(it, patchSource) }
            }
            val expectedPath = patchSource.fileSystem.getPath(maxOf(firstPath, secondPath))
            assertEquals("CREATED file already exists: $expectedPath", exception.message)
        }
    }
}
