package eu.pieland.delta

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.io.path.*
import kotlin.test.assertEquals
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
        UNIX    , UNIX      , a.0     , a.0
        UNIX    , OSX       , a.0     , a.0
        UNIX    , WIN       , a.0     , a.0
        
        UNIX    , UNIX      , a.0     , A.0
        UNIX    , OSX       , a.0     , A.0
        UNIX    , WIN       , a.0     , A.0
        
        UNIX    , UNIX      , A.0     , a.0
        UNIX    , OSX       , A.0     , a.0
        UNIX    , WIN       , A.0     , a.0
        
        OSX     , UNIX      , a.0     , A.0
        OSX     , OSX       , a.0     , A.0
        OSX     , WIN       , a.0     , A.0
        
        OSX     , UNIX      , A.0     , a.0
        OSX     , OSX       , A.0     , a.0
        OSX     , WIN       , A.0     , a.0
        
        WIN     , UNIX      , a.0     , A.0
        WIN     , OSX       , a.0     , A.0
        WIN     , WIN       , a.0     , A.0
        
        WIN     , UNIX      , A.0     , a.0
        WIN     , OSX       , A.0     , a.0
        WIN     , WIN       , A.0     , a.0
        """.trimIndent(),
        ignoreLeadingAndTrailingWhitespace = true,
        delimiter = ',',
    )
    fun `test DeltaCreator#addCopy`(patchFs: FS, patchedFs: FS, oldName: String, newName: String) {
        val [patchRoot, patchSource, patchTarget] = when (patchFs) {
            UNIX -> Triple(unixRoot, unixSource, unixTarget)
            OSX -> Triple(osxRoot, osxSource, osxTarget)
            WIN -> Triple(winRoot, winSource, winTarget)
        }
        // setup
        patchSource.resolve(oldName).newBufferedWriter().use { writer ->
            writer.append("old")
        }
        patchTarget.resolve(newName).newBufferedWriter().use { writer ->
            writer.append("updated")
        }
        val expected = patchTarget.toComparableMap()
        assertNotEquals(expected, patchSource.toComparableMap())

        // act
        val patch = Delta.create(patchSource, patchTarget, patchRoot.resolve("patch-temp.zip"), 4).readBytes()

        val [patchedRoot, patchedSource, _] = when (patchedFs) {
            UNIX -> Triple(unixRoot, unixSource, unixTarget)
            OSX -> Triple(osxRoot, osxSource, osxTarget)
            WIN -> Triple(winRoot, winSource, winTarget)
        }
        val patchZip = patchedRoot.resolve("patch.zip")
        patchZip.createParentDirectories()
        patchZip.createFile()
        patchZip.writeBytes(patch)

        patchedSource.resolve(oldName).newBufferedWriter().use { writer ->
            writer.append("old")
        }

        val _ = patchedRoot.resolve("patch.zip").inZip().use { Delta.patch(it, patchedSource) }

        // assert
        assertEquals(expected, patchedSource.toComparableMap())
    }
}
