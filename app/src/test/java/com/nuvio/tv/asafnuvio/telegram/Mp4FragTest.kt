package com.nuvio.tv.asafnuvio.telegram

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A whole ordinary MP4 rewritten as an init file and one fragment: every sample lands where its trun says. */
class Mp4FragTest {
    private fun u32(d: ByteArray, p: Int): Long =
        ((d[p].toLong() and 0xff) shl 24) or ((d[p + 1].toLong() and 0xff) shl 16) or ((d[p + 2].toLong() and 0xff) shl 8) or (d[p + 3].toLong() and 0xff)

    private fun boxes(d: ByteArray, from: Int, to: Int): List<Triple<String, Int, Int>> {
        val out = mutableListOf<Triple<String, Int, Int>>()
        var p = from
        while (p + 8 <= to) {
            val size = u32(d, p).toInt()
            out += Triple(String(d, p + 4, 4, Charsets.ISO_8859_1), p, p + size)
            if (size < 8) break
            p += size
        }
        return out
    }

    @Test
    fun rewritesEveryTestFile() {
        val files = (System.getProperty("mp4frag.files") ?: System.getenv("MP4FRAG_FILES") ?: "").split(';').filter { it.isNotBlank() }.map(::File).filter { it.exists() }
        if (files.isEmpty()) return
        for (f in files) {
            val d = f.readBytes()
            val movie = Mp4Frag.parse(d) ?: error("${f.name}: not parsed")
            assertTrue(movie.tracks.isNotEmpty())
            val init = Mp4Frag.init(movie)
            val top = boxes(init, 0, init.size).map { it.first }
            assertEquals(listOf("ftyp", "moov"), top)
            val frag = Mp4Frag.fragment(d, movie, 7, 5000)
            val parts = boxes(frag, 0, frag.size)
            assertEquals(listOf("moof", "mdat"), parts.map { it.first })
            val moof = parts[0]
            val trafs = boxes(frag, moof.second + 8, moof.third).filter { it.first == "traf" }
            assertEquals(movie.tracks.size, trafs.size)
            trafs.forEachIndexed { ti, traf ->
                val t = movie.tracks[ti]
                val inner = boxes(frag, traf.second + 8, traf.third)
                val trun = inner.first { it.first == "trun" }
                val tfdt = inner.first { it.first == "tfdt" }
                assertEquals(5000L * t.timescale / 1000, (u32(frag, tfdt.second + 12) shl 32) or u32(frag, tfdt.second + 16))
                val flags = u32(frag, trun.second + 8).toInt() and 0xffffff
                val count = u32(frag, trun.second + 12).toInt()
                assertEquals(t.samples.size, count)
                var at = moof.second + u32(frag, trun.second + 16).toInt()
                val per = 12 + (if (flags and 0x800 != 0) 4 else 0)
                for (i in 0 until count) {
                    val size = u32(frag, trun.second + 20 + i * per + 4).toInt()
                    val s = t.samples[i]
                    assertEquals(s.size, size)
                    assertArrayEquals("${f.name} track ${t.id} sample $i", d.copyOfRange(s.offset, s.offset + s.size), frag.copyOfRange(at, at + size))
                    at += size
                }
            }
            println("${f.name}: ${movie.tracks.size} tracks, ${movie.tracks.map { it.samples.size }} samples, init ${init.size} B, fragment ${frag.size} B")
            File("build/mp4frag").mkdirs()
            File("build/mp4frag/${f.nameWithoutExtension}.init.mp4").writeBytes(init)
            File("build/mp4frag/${f.nameWithoutExtension}.frag.m4s").writeBytes(frag)
        }
    }
}
