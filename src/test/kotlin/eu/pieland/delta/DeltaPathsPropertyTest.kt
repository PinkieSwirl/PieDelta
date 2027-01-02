package eu.pieland.delta

import net.jqwik.api.*
import net.jqwik.api.statistics.Statistics
import net.jqwik.kotlin.api.*
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeBytes
import kotlin.test.assertEquals

internal enum class FileContent(val value: ByteArray) {
    EMPTY(byteArrayOf()),
    SAME_ONLY("same".toByteArray()),
    DIFF_ONLY("diff".toByteArray()),
    DIFF_AND_SAME("diffsame".toByteArray()),
}

private val filePathArbitrary = run {
    val nameArbitrary = String.any().alpha().numeric()
    val directoryPathArbitrary = nameArbitrary.ofLength(1..2).list().ofSize(0..1).map { it.joinToString("/") }
    val extensionArbitrary = nameArbitrary.ofLength(1)
    combine(directoryPathArbitrary, extensionArbitrary) { path, ext -> "$path.$ext" }
}

private val fileContentArbitrary: Arbitrary<FileContent> = FileContent.entries.anyValue()

private val baseMapArbitrary = Arbitraries.maps(filePathArbitrary, fileContentArbitrary)
    .ofSize(0..50)
    .withSizeDistribution(RandomDistribution.biased())

private val fsArbitrary = FS.entries.anyValue().uniformEdgeCases().dontShrink()

internal inline fun <reified E : Enum<E>> Arbitrary<E>.uniformEdgeCases(): Arbitrary<E> {
    val enumConstants = E::class.java.enumConstants
    return edgeCases { ec -> ec.add(*enumConstants.copyOfRange(1, enumConstants.size)) }
}

internal fun Map<String, FileContent>.createOnFs(root: Path, rootPathString: String): Path =
    root.resolve(rootPathString).apply {
        createDirectories()
        this@createOnFs.forEach { [name, content] ->
            resolve(name).apply {
                createParentDirectories()
                writeBytes(content.value)
            }
        }
    }

internal object DeltaPathsPropertyTest {

    @Provide
    fun fs(): Arbitrary<Triple<FS, String, String>> {
        val x = mutableSetOf<String>()
        val nameArbitrary = fsArbitrary.flatMap { fs ->
            when (fs) {
                UNIX -> filePathArbitrary
                OSX, WIN -> filePathArbitrary.filter { x.add(it) }
            }
        }

        return combine(nameArbitrary, nameArbitrary, fsArbitrary) { name1, name2, fs ->
            Triple(fs, name1, name2)
        }
    }

    @Provide
    fun fileContent(): Arbitrary<FileContent> = fileContentArbitrary

    @Provide
    fun fsAndTwoMaps(): Arbitrary<Triple<FS, Map<String, FileContent>, Map<String, FileContent>>> {
        val mapArbitrary = fsArbitrary.flatMap { fs ->
            when (fs) {
                UNIX -> baseMapArbitrary
                OSX, WIN -> baseMapArbitrary.uniqueKeys { it.lowercase() }
            }
        }

        return combine(mapArbitrary, mapArbitrary, fsArbitrary) { map1, map2, fs ->
            Triple(fs, map1, map2)
        }
    }

    @Provide
    fun fsAndOneMap(): Arbitrary<Pair<FS, Map<String, FileContent>>> {
        val mapArbitrary = fsArbitrary.flatMap { fs ->
            when (fs) {
                UNIX -> baseMapArbitrary
                OSX, WIN -> baseMapArbitrary.uniqueKeys { it.lowercase() }
            }
        }

        return combine(mapArbitrary, fsArbitrary) { map, fs -> fs to map }
    }

    @Provide
    fun chunkSizes(): Arbitrary<Int> = Int.any().between(1, 5)

    @Property(tries = 1_000, shrinking = FULL)
    fun test(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("fsAndTwoMaps") fsAndMaps: Triple<FS, Map<String, FileContent>, Map<String, FileContent>>,
    ) {
        (val fs = first, val sourceMap = second, val targetMap = third) = fsAndMaps
        Statistics.collect(fs)
        val root = fs.createFileSystem().rootDirectories.first()
        // setup
        val source = sourceMap.createOnFs(root, "source")
        val target = targetMap.createOnFs(root, "target")
        val expected = target.toComparableMap()

        // act
        act(source, target, root, chunkSize)

        // assert
        assertEquals(expected, source.toComparableMap())
    }

    @Property(tries = 1_000, shrinking = FULL)
    fun `test with source == target`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("fsAndOneMap") fsAndMap: Pair<FS, Map<String, FileContent>>,
    ) {
        (val fs = first, val fileMap = second) = fsAndMap
        Statistics.collect(fs)
        val root = fs.createFileSystem().rootDirectories.first()
        // setup
        val source = fileMap.createOnFs(root, "source")
        val target = fileMap.createOnFs(root, "target")
        val expected = target.toComparableMap()
        assertEquals(expected, source.toComparableMap())

        // act
        act(source, target, root, chunkSize)

        // assert
        assertEquals(expected, source.toComparableMap())
    }

    @Property(tries = 10_000, shrinking = FULL)
    fun `test simple`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("fs") fsAndPaths: Triple<FS, String, String>,
        @ForAll("fileContent") fileContent1: FileContent,
        @ForAll("fileContent") fileContent2: FileContent,
    ) {
        (val fs = first, val sourcePath = second, val targetPath = third) = fsAndPaths
        val root = fs.createFileSystem().rootDirectories.first()
        // setup
        val source = mapOf(sourcePath to fileContent1).createOnFs(root, "source")
        val target = mapOf(targetPath to fileContent2).createOnFs(root, "target")
        val expected = target.toComparableMap()

        // act
        act(source, target, root, chunkSize)

        // assert
        assertEquals(expected, source.toComparableMap())
    }
}
