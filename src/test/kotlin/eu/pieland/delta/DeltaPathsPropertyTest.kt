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

private val rawKeyGenerator = run {
    val nameArbitrary = String.any().alpha().numeric()
    val pathArbitrary = nameArbitrary.ofLength(1..2).list().ofSize(0..1).map { it.joinToString("/") }
    val extensionArbitrary = nameArbitrary.ofLength(1)
    combine(pathArbitrary, extensionArbitrary) { path, ext -> "$path.$ext" }
}

private val valueGenerator: Arbitrary<FileContent> = FileContent.entries.anyValue()

private val baseMapArbitrary = Arbitraries.maps(rawKeyGenerator, valueGenerator)
    .ofSize(0..50)
    .withSizeDistribution(RandomDistribution.biased())

private val fsArbitrary = FS.entries.anyValue().uniformEdgeCases().dontShrink()

internal inline fun <reified E : Enum<E>> Arbitrary<E>.uniformEdgeCases(): Arbitrary<E> {
    val enumConstants = E::class.java.enumConstants
    return edgeCases { ec -> ec.add(*enumConstants.copyOfRange(1, enumConstants.size)) }
}

internal fun Map<String, FileContent>.createOnFileSystem2(root: Path, rootPathString: String): Path =
    root.resolve(rootPathString).apply {
        createDirectories()
        this@createOnFileSystem2.forEach { [name, content] ->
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
                UNIX -> rawKeyGenerator
                OSX, WIN -> rawKeyGenerator.filter { x.add(it) }
            }
        }

        return combine(nameArbitrary, nameArbitrary, fsArbitrary) { name1, name2, fs ->
            Triple(fs, name1, name2)
        }
    }

    @Provide
    fun fileContent(): Arbitrary<FileContent> = valueGenerator

    @Provide
    fun fileSystemAndTwoMaps(): Arbitrary<Triple<FS, Map<String, FileContent>, Map<String, FileContent>>> {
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
    fun fileSystemAndOneMaps(): Arbitrary<Pair<FS, Map<String, FileContent>>> {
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
        @ForAll("fileSystemAndTwoMaps") map: Triple<FS, Map<String, FileContent>, Map<String, FileContent>>,
    ) {
        Statistics.collect(map.first)
        val root = map.first.createFileSystem().rootDirectories.first()
        // setup
        val source = map.second.createOnFileSystem2(root, "source")
        val target = map.third.createOnFileSystem2(root, "target")
        val expected = target.toComparableMap()

        // act
        act(source, target, root, chunkSize)

        // assert
        assertEquals(expected, source.toComparableMap())
    }

    @Property(tries = 1_000, shrinking = FULL)
    fun `test with source == target`(
        @ForAll("chunkSizes") chunkSize: Int,
        @ForAll("fileSystemAndOneMaps") map: Pair<FS, Map<String, FileContent>>,
    ) {
        Statistics.collect(map.first)
        val root = map.first.createFileSystem().rootDirectories.first()
        // setup
        val source = map.second.createOnFileSystem2(root, "source")
        val target = map.second.createOnFileSystem2(root, "target")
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
        @ForAll("fs") paths: Triple<FS, String, String>,
        @ForAll("fileContent") fileContent1: FileContent,
        @ForAll("fileContent") fileContent2: FileContent,
    ) {
        val root = paths.first.createFileSystem().rootDirectories.first()
        // setup
        val source = mapOf(paths.second to fileContent1).createOnFileSystem2(root, "source")
        val target = mapOf(paths.third to fileContent2).createOnFileSystem2(root, "target")
        val expected = target.toComparableMap()

        // act
        act(source, target, root, chunkSize)

        // assert
        assertEquals(expected, source.toComparableMap())
    }
}
