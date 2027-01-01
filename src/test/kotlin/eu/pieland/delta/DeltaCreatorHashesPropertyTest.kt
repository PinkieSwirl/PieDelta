package eu.pieland.delta

import net.jqwik.api.*
import net.jqwik.api.arbitraries.FloatArbitrary
import net.jqwik.kotlin.api.any
import org.junit.jupiter.api.assertDoesNotThrow
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal class DeltaCreatorHashesPropertyTest {

    private val powerOfTwos = IntArray(31) { 1 shl it }.toSet()

    @Provide
    fun loadFactor(): FloatArbitrary = Float.any().between(0.5f, true, 1f, false)

    @Provide
    fun invalidLoadFactor(): Arbitrary<Float> = Arbitraries.oneOf(
        Float.any().filter { it !in 0.5f..<1f },
        Arbitraries.of(Float.NaN),
    )

    @Provide
    fun initialSize(): Arbitrary<Int> = Int.any(1..10).map { 1 shl it }

    @Provide
    fun allInitialSize(): Arbitrary<Int> = Int.any(1..29).map { 1 shl it }

    @Provide
    fun invalidInitialSize(): Arbitrary<Int> = Arbitraries.oneOf(
        Int.any().filter { it !in powerOfTwos },
        Arbitraries.of(1),
    )

    @Property
    @Tag("slow")
    fun `valid initialization`(@ForAll("allInitialSize") initialSize: Int, @ForAll("loadFactor") loadFactor: Float) {
        assertDoesNotThrow { DeltaCreatorHashes(initialSize = initialSize, loadFactor = loadFactor) }
    }

    @Property
    fun `valid small initialization`(@ForAll("initialSize") initialSize: Int, @ForAll("loadFactor") loadFactor: Float) {
        assertDoesNotThrow { DeltaCreatorHashes(initialSize = initialSize, loadFactor = loadFactor) }
    }

    @Property
    fun `initialSize is invalid`(
        @ForAll("invalidInitialSize") invalidInitialSize: Int,
        @ForAll("loadFactor") loadFactor: Float,
    ) {
        val e = assertFailsWith<IllegalArgumentException> {
            DeltaCreatorHashes(initialSize = invalidInitialSize, loadFactor = loadFactor)
        }
        assertEquals("'initialCapacity' must be a power of 2 > 1 and <= 536870912: $invalidInitialSize", e.message)
    }

    @Property
    fun `loadFactor is outside the valid range`(
        @ForAll("initialSize") initialSize: Int,
        @ForAll("invalidLoadFactor") invalidLoadFactor: Float,
    ) {
        val e = assertFailsWith<IllegalArgumentException> {
            DeltaCreatorHashes(initialSize = initialSize, loadFactor = invalidLoadFactor)
        }
        assertEquals("'loadFactor' must be >= 0.5 and < 1: $invalidLoadFactor", e.message)
    }

    @Property
    fun `zero key can be stored`(@ForAll("initialSize") initialSize: Int, @ForAll("loadFactor") loadFactor: Float) {
        val hashes = DeltaCreatorHashes(initialSize = initialSize, loadFactor = loadFactor)

        hashes.putIfAbsent(0, 7L)
        hashes.putIfAbsent(0, 11L)

        assertEquals(7L, hashes[DeltaCreatorChecksum()])
    }

    @Property
    fun `zero value can be stored`(@ForAll("initialSize") initialSize: Int, @ForAll("loadFactor") loadFactor: Float) {
        val hashes = DeltaCreatorHashes(initialSize = initialSize, loadFactor = loadFactor)

        hashes.putIfAbsent(1, 0L)
        hashes.putIfAbsent(1, 10L)

        assertEquals(0L, hashes[DeltaCreatorChecksum(1)])
    }

    @Property
    fun `empty value cannot be stored`(
        @ForAll("initialSize") initialSize: Int,
        @ForAll("loadFactor") loadFactor: Float,
    ) {
        val hashes = DeltaCreatorHashes(initialSize = initialSize, loadFactor = loadFactor)

        hashes.putIfAbsent(0, -1)
        hashes.putIfAbsent(0, 1)

        assertEquals(1L, hashes[DeltaCreatorChecksum()])
    }
}
