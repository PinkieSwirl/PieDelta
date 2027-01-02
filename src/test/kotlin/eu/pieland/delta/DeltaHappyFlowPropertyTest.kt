package eu.pieland.delta

import net.jqwik.api.*
import net.jqwik.kotlin.api.any
import net.jqwik.kotlin.api.combine
import net.jqwik.kotlin.api.ofLength
import net.jqwik.kotlin.api.ofSize
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.*
import kotlin.test.assertEquals

internal const val SAME = "same"

private val pathSegments = String.any().alpha().numeric().ofLength(1..2).list().ofSize(0..2)
private val extensions = String.any().alpha().numeric().ofLength(1)
private val unixFilenames = combine(pathSegments, extensions) { segments, extension ->
    "${segments.joinToString("/")}.$extension"
}
private val osxFilenames = combine(
    String.any().withChars('é', '\u0301').alpha().numeric().ofLength(1..2).list().ofSize(0..2),
    extensions,
) { segments, extension ->
    "${segments.joinToString("/")}.$extension"
}
private val winFilenames = combine(pathSegments, extensions) { segments, extension ->
    "${segments.joinToString("\\")}.$extension"
}
private val portableDirectorySegments = String.any().withCharRange('a', 'z').numeric().ofLength(1..2)
    .list()
    .ofSize(0..1)
private val portableFilenames = combine(
    portableDirectorySegments,
    String.any().alpha().numeric().ofLength(1..2),
    extensions,
) { directories, filename, extension ->
    (directories + "$filename.$extension").joinToString("/")
}
private val fileContents = combine(
    Int.any(0..100),
    Int.any(0..500),
    String.any().ofLength(1..100000).withoutEdgeCases(),
    Arbitraries.just(SAME),
) { randomCount, sameCount, random, same ->
    random.repeat(randomCount) + same.repeat(sameCount)
}.map { it.toByteArray() }

internal object DeltaHappyFlowPropertyTest {

    private fun filenameMap(filenames: Arbitrary<String>): Arbitrary<Map<String, ByteArray>> =
        Arbitraries.maps(filenames, fileContents)
            .ofSize(0..5)
            .withSizeDistribution(RandomDistribution.biased())

    @Provide
    fun unixFilenameMap(): Arbitrary<Map<String, ByteArray>> = filenameMap(unixFilenames)

    @Provide
    fun osxFilenameMap(): Arbitrary<Map<String, ByteArray>> = filenameMap(osxFilenames)

    @Provide
    fun winFilenameMap(): Arbitrary<Map<String, ByteArray>> = filenameMap(winFilenames)

    @Provide
    fun portableFilenameMap(): Arbitrary<Map<String, ByteArray>> = Arbitraries.maps(portableFilenames, fileContents)
        .uniqueKeys { it.lowercase() }
        .ofSize(0..5)
        .withSizeDistribution(RandomDistribution.biased())

    @Provide
    fun chunkSizes(): Arbitrary<Int> = Int.any().between(1, Int.MAX_VALUE / 8)

    @Property(tries = 100)
    fun `UNIX to UNIX`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("unixFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("unixFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyDelta(UNIX, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `UNIX to OSX`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("portableFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("portableFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyPortableDelta(UNIX, OSX, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `UNIX to WIN`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("portableFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("portableFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyPortableDelta(UNIX, WIN, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `OSX to UNIX`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("portableFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("portableFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyPortableDelta(OSX, UNIX, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `OSX to OSX`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("osxFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("osxFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyDelta(OSX, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `OSX to WIN`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("portableFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("portableFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyPortableDelta(OSX, WIN, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `WIN to UNIX`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("portableFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("portableFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyPortableDelta(WIN, UNIX, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `WIN to OSX`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("portableFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("portableFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyPortableDelta(WIN, OSX, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `WIN to WIN`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("winFilenameMap") sourceMap: Map<String, ByteArray>,
        @ForAll("winFilenameMap") targetMap: Map<String, ByteArray>,
    ) {
        verifyDelta(WIN, sourceMap, targetMap, chunkSize)
    }

    @Property(tries = 100)
    fun `UNIX with source == target`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("unixFilenameMap") map: Map<String, ByteArray>,
    ) {
        verifyDelta(UNIX, map, map, chunkSize, expectSame = true)
    }

    @Property(tries = 100)
    fun `OSX with source == target`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("osxFilenameMap") map: Map<String, ByteArray>,
    ) {
        verifyDelta(OSX, map, map, chunkSize, expectSame = true)
    }

    @Property(tries = 100)
    fun `WIN with source == target`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("winFilenameMap") map: Map<String, ByteArray>,
    ) {
        verifyDelta(WIN, map, map, chunkSize, expectSame = true)
    }

    private fun verifyDelta(
        fs: FS,
        sourceMap: Map<String, ByteArray>,
        targetMap: Map<String, ByteArray>,
        chunkSize: Int,
        expectSame: Boolean = false,
    ) {
        fs.createFileSystem().use { fileSystem ->
            val root = fileSystem.rootDirectories.first()
            val source = sourceMap.createOnFs(root, "source")
            val target = targetMap.createOnFs(root, "target")
            val expected = target.toComparableMap()
            if (expectSame) assertEquals(expected, source.toComparableMap())

            act(source, target, root, chunkSize)

            assertEquals(expected, source.toComparableMap())
        }
    }

    private fun verifyPortableDelta(
        createFs: FS,
        patchFs: FS,
        sourceMap: Map<String, ByteArray>,
        targetMap: Map<String, ByteArray>,
        chunkSize: Int,
    ) {
        createFs.createFileSystem().use { createFileSystem ->
            patchFs.createFileSystem().use { patchFileSystem ->
                val createRoot = createFileSystem.rootDirectories.first()
                val patchRoot = patchFileSystem.rootDirectories.first()
                val source = sourceMap.createOnFs(createRoot, "source")
                val target = targetMap.createOnFs(createRoot, "target")
                val expected = target.toComparableMap()
                val copiedSource = source.copyTreeTo(patchRoot)
                assertEquals(source.toComparableMap(), copiedSource.toComparableMap())

                val patch = Delta.create(source, target, createRoot.resolve("patch.zip"), chunkSize)
                val patchPath = patchRoot.resolve("patch.zip")
                patchPath.writeBytes(patch.readBytes())
                patchPath.inZip().use { val _ = Delta.patch(it, copiedSource) }

                assertEquals(expected, copiedSource.toComparableMap())
            }
        }
    }

    private fun Path.copyTreeTo(root: Path): Path {
        val copy = root.resolve(fileName.toString()).createDirectories()
        Files.walk(this).use { paths ->
            paths.skip(1).forEach { path ->
                val copiedPath = copy.resolve(path.relativeTo(this).invariantSeparatorsPathString)
                if (path.isDirectory()) {
                    copiedPath.createDirectories()
                } else {
                    copiedPath.createParentDirectories()
                    copiedPath.writeBytes(path.readBytes())
                }
            }
        }
        return copy
    }
}
