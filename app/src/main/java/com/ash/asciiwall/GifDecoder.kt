package com.ash.asciiwall

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A small GIF reader written for this app, so the frames, the per-frame delays
 * and the loop flag are all ours. `android.graphics.Movie` cannot give the real
 * per-frame delays, and `ImageDecoder` hides the frames inside a drawable, so
 * neither fits a wallpaper that has to run every frame through the ASCII
 * pipeline.
 *
 * Memory is capped before a single pixel is decoded: the frame count is counted
 * first, then the stored frame edge is chosen so all frames together fit in
 * [PIXEL_BUDGET]. Frames are stored downscaled, ready for the ASCII pass.
 */
object GifDecoder {

    /** Hard cap on stored frames. */
    const val MAX_FRAMES = 120
    /** Stored frame long edge, in pixels: no bigger than this. */
    const val MAX_EDGE = 512
    /** …and no smaller than this, or the tone pass sees mush. */
    const val MIN_EDGE = 160
    /** Total memory for all stored frames. */
    const val PIXEL_BUDGET = 24 * 1024 * 1024
    /** A delay under this is treated as "no delay", as browsers do. */
    const val MIN_DELAY_MS = 20
    const val DEFAULT_DELAY_MS = 100

    class Frames(
        val frames: List<Bitmap>,
        val delays: IntArray,
        /** 0 means forever. */
        val loops: Int,
        /** Long edge the frames were stored at. */
        val edge: Int
    ) {
        val bytes: Long get() = frames.sumOf { it.byteCount.toLong() }
    }

    fun isGif(head: ByteArray): Boolean =
        head.size >= 6 && head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == '8'.code.toByte()

    /** Reads the header only, so a share intent can be sorted out cheaply. */
    fun looksLikeGif(head: ByteArray): Boolean = isGif(head)

    fun decode(bytes: ByteArray): Frames? {
        val header = try {
            parseHeader(bytes)
        } catch (_: Throwable) {
            return null
        } ?: return null

        val total = try {
            countFrames(bytes)
        } catch (_: Throwable) {
            0
        }
        if (total <= 0) return null
        val keep = min(total, MAX_FRAMES)
        val edge = edgeFor(header.width, header.height, keep)

        return try {
            decodeFrames(bytes, header, keep, edge)
        } catch (t: Throwable) {
            android.util.Log.w("GifDecoder", "frame decode failed", t)
            null
        }
    }

    // ------------------------------------------------------------------ parse

    private class Header(
        val width: Int,
        val height: Int,
        val globalTable: IntArray?,
        val background: Int
    )

    private fun parseHeader(b: ByteArray): Header? {
        if (!isGif(b)) return null
        var p = 6
        if (p + 7 > b.size) return null
        val width = u16(b, p); p += 2
        val height = u16(b, p); p += 2
        val packed = b[p].toInt() and 0xFF; p += 1
        val bg = b[p].toInt() and 0xFF; p += 1
        p += 1 // aspect ratio
        if (width <= 0 || height <= 0) return null
        var table: IntArray? = null
        if (packed and 0x80 != 0) {
            val size = 2 shl (packed and 0x07)
            table = readTable(b, p, size)
        }
        return Header(width, height, table, bg)
    }

    private fun readTable(b: ByteArray, start: Int, entries: Int): IntArray {
        val out = IntArray(entries)
        var p = start
        for (i in 0 until entries) {
            if (p + 2 >= b.size) break
            val r = b[p].toInt() and 0xFF
            val g = b[p + 1].toInt() and 0xFF
            val bl = b[p + 2].toInt() and 0xFF
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            p += 3
        }
        return out
    }

    private fun u16(b: ByteArray, p: Int): Int =
        (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)

    /** Walks the blocks without decoding pixels, to count the frames. */
    private fun countFrames(b: ByteArray): Int {
        var p = 6
        if (p + 7 > b.size) return 0
        val packed = b[p + 4].toInt() and 0xFF
        p += 7
        if (packed and 0x80 != 0) p += 3 * (2 shl (packed and 0x07))
        var count = 0
        while (p < b.size) {
            when (b[p].toInt() and 0xFF) {
                0x3B -> return count
                0x21 -> {
                    p += 2 // introducer + label
                    p = skipBlocks(b, p)
                }
                0x2C -> {
                    count++
                    if (p + 10 > b.size) return count
                    val ip = b[p + 9].toInt() and 0xFF
                    p += 10
                    if (ip and 0x80 != 0) p += 3 * (2 shl (ip and 0x07))
                    p += 1 // LZW minimum code size
                    p = skipBlocks(b, p)
                }
                else -> return count
            }
        }
        return count
    }

    private fun skipBlocks(b: ByteArray, start: Int): Int {
        var p = start
        while (p < b.size) {
            val len = b[p].toInt() and 0xFF
            p += 1
            if (len == 0) return p
            p += len
        }
        return b.size
    }

    /**
     * Long edge for the stored frames: all [keep] frames together stay inside
     * [PIXEL_BUDGET] bytes of ARGB pixels, never upscaled past the source.
     */
    private fun edgeFor(srcW: Int, srcH: Int, keep: Int): Int {
        val longEdge = max(srcW, srcH).toFloat()
        val ratio = min(srcW, srcH) / longEdge
        val perFrame = PIXEL_BUDGET / max(1, keep)
        val fit = sqrt(perFrame.toDouble() / (4.0 * ratio)).toInt()
        return fit.coerceIn(MIN_EDGE, MAX_EDGE).coerceAtMost(longEdge.toInt().coerceAtLeast(1))
    }

    // ----------------------------------------------------------------- decode

    private fun decodeFrames(b: ByteArray, header: Header, keep: Int, edge: Int): Frames? {
        val sw = header.width
        val sh = header.height
        val scale = edge.toFloat() / max(sw, sh)
        val tw = max(1, (sw * scale).toInt())
        val th = max(1, (sh * scale).toInt())

        val canvas = IntArray(sw * sh)
        val saved = IntArray(sw * sh)
        val frames = ArrayList<Bitmap>(keep)
        val delays = IntArray(keep)

        var p = 6
        if (p + 7 > b.size) return null
        val lsd = b[p + 4].toInt() and 0xFF
        p += 7
        var globalTable = header.globalTable
        if (lsd and 0x80 != 0) {
            val size = 2 shl (lsd and 0x07)
            if (globalTable == null) globalTable = readTable(b, p, size)
            p += 3 * size
        }

        var delay = DEFAULT_DELAY_MS
        var transparent = -1
        var disposal = 1
        var loops = 1

        while (p < b.size && frames.size < keep) {
            val introducer = b[p].toInt() and 0xFF
            if (introducer == 0x3B) break
            if (introducer == 0x21) {
                val label = if (p + 1 < b.size) b[p + 1].toInt() and 0xFF else 0
                p += 2
                if (label == 0xF9) {
                    val size = if (p < b.size) b[p].toInt() and 0xFF else 0
                    if (size >= 4 && p + 4 < b.size) {
                        val packed = b[p + 1].toInt() and 0xFF
                        disposal = (packed shr 2) and 0x07
                        transparent = if (packed and 0x01 != 0) b[p + 4].toInt() and 0xFF else -1
                        val raw = u16(b, p + 2) * 10
                        delay = if (raw < MIN_DELAY_MS) DEFAULT_DELAY_MS else min(raw, 1000)
                    }
                    p = skipBlocks(b, p)
                } else if (label == 0xFF) {
                    val size = if (p < b.size) b[p].toInt() and 0xFF else 0
                    val id = buildString {
                        for (k in 0 until min(size, 11)) {
                            val idx = p + 1 + k
                            if (idx < b.size) append((b[idx].toInt() and 0xFF).toChar())
                        }
                    }
                    var q = p + 1 + size
                    if (id.startsWith("NETSCAPE")) {
                        // sub-block: 03 01 <loop lo> <loop hi>
                        if (q + 3 < b.size && (b[q].toInt() and 0xFF) >= 3 &&
                            (b[q + 1].toInt() and 0xFF) == 1
                        ) {
                            loops = u16(b, q + 2)
                        }
                    }
                    p = skipBlocks(b, q)
                } else {
                    p = skipBlocks(b, p)
                }
            } else if (introducer == 0x2C) {
                if (p + 10 > b.size) break
                val left = u16(b, p + 1)
                val top = u16(b, p + 3)
                val iw = u16(b, p + 5)
                val ih = u16(b, p + 7)
                val packed = b[p + 9].toInt() and 0xFF
                p += 10
                var table = globalTable
                if (packed and 0x80 != 0) {
                    val size = 2 shl (packed and 0x07)
                    table = readTable(b, p, size)
                    p += 3 * size
                }
                val interlaced = packed and 0x40 != 0
                val minCode = if (p < b.size) b[p].toInt() and 0xFF else 8
                p += 1
                val data = collectBlocks(b, p)
                p = data.second
                val indices = lzw(minCode, data.first, iw * ih) ?: break

                if (disposal == 3) System.arraycopy(canvas, 0, saved, 0, canvas.size)
                val rows = if (interlaced) interlacedRows(ih) else null
                val pal = table ?: globalTable
                if (pal != null) {
                    for (row in 0 until ih) {
                        val y = top + (if (rows != null) rows[row] else row)
                        if (y < 0 || y >= sh) continue
                        val rowStart = y * sw
                        val srcRow = row * iw
                        for (col in 0 until iw) {
                            val x = left + col
                            if (x < 0 || x >= sw) continue
                            val idx = indices[srcRow + col].toInt() and 0xFF
                            if (idx == transparent) continue
                            if (idx >= pal.size) continue
                            canvas[rowStart + x] = pal[idx]
                        }
                    }
                }

                val full = Bitmap.createBitmap(canvas, sw, sh, Bitmap.Config.ARGB_8888)
                val small = if (tw == sw && th == sh) full else {
                    Bitmap.createScaledBitmap(full, tw, th, true).also { full.recycle() }
                }
                frames.add(small)
                delays[frames.size - 1] = delay

                // Disposal: 2 clears the frame's box, 3 puts the old picture back.
                if (disposal == 2) {
                    for (row in 0 until ih) {
                        val y = top + (if (rows != null) rows[row] else row)
                        if (y < 0 || y >= sh) continue
                        val rowStart = y * sw
                        for (col in 0 until iw) {
                            val x = left + col
                            if (x < 0 || x >= sw) continue
                            canvas[rowStart + x] = 0
                        }
                    }
                } else if (disposal == 3) {
                    System.arraycopy(saved, 0, canvas, 0, canvas.size)
                }
                delay = DEFAULT_DELAY_MS
                transparent = -1
                disposal = 1
            } else {
                break
            }
        }
        if (frames.isEmpty()) return null
        return Frames(frames, delays.copyOf(frames.size), if (loops == 0) 0 else loops, edge)
    }

    /** Row order for an interlaced frame. */
    private fun interlacedRows(h: Int): IntArray {
        val rows = IntArray(h)
        var i = 0
        for (pass in 0 until 4) {
            val start = when (pass) { 0 -> 0; 1 -> 4; 2 -> 2; else -> 1 }
            val step = when (pass) { 0 -> 8; 1 -> 8; 2 -> 4; else -> 2 }
            var y = start
            while (y < h && i < h) {
                rows[i++] = y
                y += step
            }
        }
        return rows
    }

    private fun collectBlocks(b: ByteArray, start: Int): Pair<ByteArray, Int> {
        var p = start
        var size = 0
        var q = p
        while (q < b.size) {
            val len = b[q].toInt() and 0xFF
            q += 1
            if (len == 0) break
            size += len
            q += len
        }
        val out = ByteArray(size)
        p = start
        var o = 0
        while (p < b.size) {
            val len = b[p].toInt() and 0xFF
            p += 1
            if (len == 0) break
            val end = min(b.size, p + len)
            System.arraycopy(b, p, out, o, end - p)
            o += end - p
            p += len
        }
        return out to p
    }

    /** GIF LZW, with the variable code width the format needs. */
    private fun lzw(minCode: Int, data: ByteArray, pixelCount: Int): ByteArray? {
        if (pixelCount <= 0) return null
        if (minCode < 2 || minCode > 11) return null
        val clear = 1 shl minCode
        val end = clear + 1
        val out = ByteArray(pixelCount)
        var outPos = 0

        val prefix = IntArray(4096)
        val suffix = IntArray(4096)
        val stack = IntArray(4097)
        for (i in 0 until clear) { prefix[i] = -1; suffix[i] = i }

        var size = minCode + 1
        var next = end + 1
        var old = -1
        var first = 0
        var bitPos = 0
        val totalBits = data.size * 8

        while (outPos < pixelCount) {
            if (bitPos + size > totalBits) break
            // GIF packs its codes least significant bit first.
            var code = 0
            var k = 0
            while (k < size) {
                val at = bitPos + k
                val bit = (data[at shr 3].toInt() shr (at and 7)) and 1
                code = code or (bit shl k)
                k++
            }
            bitPos += size

            if (code == clear) {
                size = minCode + 1
                next = end + 1
                old = -1
                continue
            }
            if (code == end) break
            if (old == -1) {
                if (code >= clear) break
                out[outPos++] = code.toByte()
                old = code
                first = code
                continue
            }
            var c = code
            var sp = 0
            if (code >= next) {
                stack[sp++] = first
                c = old
            }
            var guard = 0
            while (c >= clear && guard++ < 4090) {
                stack[sp++] = suffix[c]
                c = prefix[c]
                if (c < 0) break
            }
            if (c < 0) break
            first = c
            stack[sp++] = c
            while (sp > 0 && outPos < pixelCount) out[outPos++] = stack[--sp].toByte()

            if (next < 4096) {
                prefix[next] = old
                suffix[next] = first
                next++
                if (next > (1 shl size) - 1 && size < 12) size++
            }
            old = code
        }
        return out
    }
}
