package com.chessvision.ai.core.engine

/**
 * The exact lines this app puts on the engine's stdin.
 *
 * Kept in one place so the strings can be asserted by a test instead of being buried in the
 * protocol code: options must reach the engine before `isready`, and a search is a time budget
 * with a depth ceiling rather than a fixed depth.
 */
object UciCommands {

    /** Hard ceiling so a fast phone does not spend the whole budget on one very deep line. */
    const val DEFAULT_MAX_DEPTH = 22

    fun threads(value: Int): String = "setoption name Threads value $value"

    fun hash(mb: Int): String = "setoption name Hash value $mb"

    /** Option lines, then `isready`. This order is what the engine expects. */
    fun startup(threads: Int, hashMb: Int): List<String> = listOf(
        threads(threads),
        hash(hashMb),
        "isready",
    )

    fun position(fen: String): String = "position fen $fen"

    /** Time-budgeted search: `movetime` decides when it stops, `depth` caps it. */
    fun search(movetimeMs: Long, maxDepth: Int = DEFAULT_MAX_DEPTH): String =
        "go movetime $movetimeMs depth $maxDepth"
}
