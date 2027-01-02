package com.nuvio.tv.asafnuvio.telegram

import java.io.File

/**
 * AsafNuvio TV: how much of the box's storage Telegram's films may take. TDLib writes every film it plays to disk, so
 * on a TV with little room the films before this one have to go first (a Sony with a few hundred MB free, 2027-01-02:
 * "the cache keeps growing until the TV has no room").
 */
internal object TgDisk {
    private const val MB = 1024L * 1024L
    /** What Android and the rest of the app need to keep working. */
    const val RESERVE = 600 * MB
    private const val MOST = 3072 * MB
    private const val KEEP_RECENT_S = 3600
    /** Long enough for the film that is just starting, which is written to all the time. */
    private const val KEEP_STARTING_S = 90

    data class Tidy(val maxBytes: Long, val immunitySeconds: Int)

    /**
     * [free]: bytes free now, [held]: what Telegram's films take, [need]: bytes still to come of the film about to
     * play (0 when nothing plays). With room for all of it, the last hour's films stay for a resume.
     */
    fun tidy(free: Long, held: Long, need: Long): Tidy {
        val room = free + held
        val share = minOf(MOST, room / 3)
        val tight = free - need < RESERVE
        if (!tight) return Tidy(maxOf(share, minOf(500 * MB, room - RESERVE)), KEEP_RECENT_S)
        return Tidy(minOf(share, room - RESERVE - need).coerceAtLeast(0L), KEEP_STARTING_S)
    }

    /**
     * Bytes to ask for ahead of the player, 0 for the whole film. A film that does not fit is taken in parts, and what
     * was played is dropped on the way.
     */
    fun window(free: Long, need: Long): Long =
        if (need <= free - RESERVE) 0L else ((free - RESERVE) / 2).coerceIn(48 * MB, 256 * MB)

    /** The next part does not fit next to what is on disk already. */
    fun dropPlayed(free: Long, window: Long): Boolean = window > 0L && free < RESERVE / 2 + window

    /** Bytes Telegram's films take on disk, half-downloaded ones included (they have holes: blocks count, not length). */
    fun held(cacheDir: File): Long = runCatching {
        cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith("tdlib-files") }.orEmpty().sumOf { root ->
            listOf("videos", "documents", "temp").sumOf { name ->
                File(root, name).listFiles().orEmpty().filter { it.isFile }.sumOf(::onDisk)
            }
        }
    }.getOrDefault(0L)

    private fun onDisk(file: File): Long =
        runCatching { android.system.Os.stat(file.path).st_blocks * 512L }.getOrDefault(file.length())
}
