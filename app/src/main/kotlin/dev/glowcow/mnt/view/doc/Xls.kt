package dev.glowcow.mnt.view.doc

import dev.glowcow.mnt.view.doc.Cfb.Companion.f64
import dev.glowcow.mnt.view.doc.Cfb.Companion.u16
import dev.glowcow.mnt.view.doc.Cfb.Companion.u32
import java.io.IOException

/** An Excel 97–2003 workbook (BIFF8): its visible sheets, the cells' values shown as their formats say. */
object Xls {
    private class Record(val type: Int, val data: ByteArray, val at: Int)

    fun convert(bytes: ByteArray): Converted {
        val cfb = Cfb(bytes)
        val book = cfb.stream("Workbook") ?: cfb.stream("Book") ?: throw IOException("No Workbook stream")
        val records = records(book)
        var strings: List<String> = emptyList()
        val formats = HashMap<Int, String>()
        val xfs = ArrayList<Int>()
        val fonts = ArrayList<ByteArray>()
        val xfData = ArrayList<ByteArray>()
        val palette = Colors.INDEXED.copyOf()
        var date1904 = false
        val sheets = ArrayList<Triple<String, Int, Int>>()
        var i = 0
        // The globals come first, up to their EOF.
        while (i < records.size && records[i].type != 0x000A) {
            val record = records[i]
            when (record.type) {
                0x002F -> throw IOException("The workbook is encrypted")
                0x00FC -> {
                    val parts = arrayListOf(record.data)
                    while (i + 1 < records.size && records[i + 1].type == 0x003C) parts += records[++i].data
                    strings = sst(parts)
                }
                0x041E -> formats[u16(record.data, 0)] = unicode(record.data, 2, u16(record.data, 2), 4).first
                0x00E0 -> {
                    xfs += u16(record.data, 2)
                    xfData += record.data
                }
                0x0031 -> fonts += record.data
                0x0092 -> for (index in 0 until minOf(u16(record.data, 0), 56)) {
                    val at = 2 + index * 4
                    if (at + 2 < record.data.size) palette[8 + index] = (record.data[at].toInt() and 0xFF shl 16) or (record.data[at + 1].toInt() and 0xFF shl 8) or (record.data[at + 2].toInt() and 0xFF)
                }
                0x0022 -> date1904 = u16(record.data, 0) == 1
                0x0085 -> {
                    val cch = record.data[6].toInt() and 0xFF
                    sheets += Triple(unicode(record.data, 6, cch, 7).first, u32(record.data, 0), (record.data[4].toInt() and 0x03))
                }
            }
            i++
        }
        val byOffset = records.withIndex().associate { it.value.at to it.index }
        val fontSize = fonts.firstOrNull()?.let { u16(it, 0) / 20f } ?: 10f
        val looks = xfData.map { look(it, fonts, palette, fontSize) }
        val pages = sheets.filter { it.third == 0 }.mapNotNull { (name, offset, _) ->
            val start = byOffset[offset] ?: return@mapNotNull null
            val sheet = Sheet(name)
            sheet.looks = looks
            sheet.fontSize = fontSize
            sheet.defaultHeight = 12.75f
            var next = start + 1
            var formulaCell: Pair<Int, Int>? = null
            var formulaXf = 0
            while (next < records.size && records[next].type != 0x000A) {
                val record = records[next]
                val data = record.data
                fun number(row: Int, col: Int, xf: Int, value: Double) {
                    val id = xfs.getOrElse(xf) { 0 }
                    val shown = NumberFormat.format(value, id, formats[id], date1904)
                    sheet.put(row, col, shown.text, number = true, look = xf, color = shown.color)
                }
                when (record.type) {
                    0x00FD -> strings.getOrNull(u32(data, 6))?.let { sheet.put(u16(data, 0), u16(data, 2), it, look = u16(data, 4)) }
                    0x0204, 0x00D6 -> sheet.put(u16(data, 0), u16(data, 2), unicode(data, 6, u16(data, 6), 8).first, look = u16(data, 4))
                    0x0201 -> sheet.put(u16(data, 0), u16(data, 2), "", look = u16(data, 4))
                    0x00BE -> for (index in 0 until (data.size - 6) / 2) sheet.put(u16(data, 0), u16(data, 2) + index, "", look = u16(data, 4 + index * 2))
                    0x007D -> {
                        val hidden = u16(data, 8) and 0x01 != 0
                        for (column in u16(data, 0)..minOf(u16(data, 2), Sheets.MAX_COLUMNS - 1)) {
                            sheet.widths[column] = u16(data, 4) / 256f
                            if (hidden) sheet.hiddenColumns += column
                        }
                    }
                    0x0055 -> sheet.defaultWidth = u16(data, 0) + 0.71f
                    0x0099 -> sheet.defaultWidth = u16(data, 0) / 256f
                    0x0225 -> sheet.defaultHeight = u16(data, 2) / 20f
                    0x0208 -> {
                        val flags = u16(data, 12)
                        if (flags and 0x20 != 0) sheet.hiddenRows += u16(data, 0)
                        if (flags and 0x40 != 0) sheet.heights[u16(data, 0)] = (u16(data, 6) and 0x7FFF) / 20f
                    }
                    0x023E -> if (u16(data, 0) and 0x02 == 0) sheet.grid = false
                    0x0203 -> number(u16(data, 0), u16(data, 2), u16(data, 4), f64(data, 6))
                    0x027E -> number(u16(data, 0), u16(data, 2), u16(data, 4), rk(u32(data, 6)))
                    0x00BD -> {
                        val row = u16(data, 0)
                        val first = u16(data, 2)
                        val count = (data.size - 6) / 6
                        for (index in 0 until count) number(row, first + index, u16(data, 4 + index * 6), rk(u32(data, 6 + index * 6)))
                    }
                    0x0205 -> {
                        val value = data[6].toInt() and 0xFF
                        sheet.put(u16(data, 0), u16(data, 2), if (data[7].toInt() == 0) (if (value != 0) "TRUE" else "FALSE") else error(value), look = u16(data, 4))
                    }
                    0x0006 -> {
                        val row = u16(data, 0)
                        val col = u16(data, 2)
                        val xf = u16(data, 4)
                        if (u16(data, 12) == 0xFFFF) {
                            when (data[6].toInt()) {
                                0 -> {
                                    formulaCell = row to col
                                    formulaXf = xf
                                }
                                1 -> sheet.put(row, col, if (data[8].toInt() != 0) "TRUE" else "FALSE", look = xf)
                                2 -> sheet.put(row, col, error(data[8].toInt() and 0xFF), look = xf)
                                3 -> sheet.put(row, col, "", look = xf)
                            }
                        } else {
                            number(row, col, u16(data, 4), f64(data, 6))
                        }
                    }
                    0x0207 -> formulaCell?.let { (row, col) ->
                        sheet.put(row, col, unicode(data, 0, u16(data, 0), 2).first, look = formulaXf)
                        formulaCell = null
                    }
                    0x00E5 -> for (index in 0 until u16(data, 0)) {
                        val at = 2 + index * 8
                        sheet.merge(u16(data, at), u16(data, at + 4), u16(data, at + 2), u16(data, at + 6))
                    }
                }
                next++
            }
            Converted.Part(name, Sheets.html(sheet))
        }
        return Converted(pages)
    }

    // A cell format (XF) as a look: its font (FONT), alignment, edges and fill, colours from the workbook's palette.
    private fun look(xf: ByteArray, fonts: List<ByteArray>, palette: IntArray, baseSize: Float): CellLook {
        if (xf.size < 20) return CellLook()
        // There is no font 4: the numbers above it are one more than their place.
        val ifnt = u16(xf, 0).let { if (it >= 4) it - 1 else it }
        val font = fonts.getOrNull(ifnt)
        fun color(icv: Int): Int? = if (icv in 0..63) palette[icv] else null
        val align = xf[6].toInt() and 0xFF
        val styles = u16(xf, 10)
        val sides = u16(xf, 12)
        val more = u32(xf, 14)
        val fill = u16(xf, 18)
        fun edge(style: Int, icv: Int) = Edge.of(EDGES.getOrNull(style), color(icv))
        val size = font?.let { u16(it, 0) / 20f }
        return CellLook(
            bold = font != null && u16(font, 6) >= 600,
            italic = font != null && u16(font, 2) and 0x02 != 0,
            underline = font != null && (font[10].toInt() and 0xFF) != 0,
            strike = font != null && u16(font, 2) and 0x08 != 0,
            size = size?.takeIf { it != baseSize },
            face = font?.let { Xlsx.face(unicode(it, 14, it[14].toInt() and 0xFF, 15).first) },
            color = font?.let { color(u16(it, 4)) }?.takeIf { it != 0 },
            fill = if (more ushr 26 == 0) null else color(fill and 0x7F),
            left = edge(styles and 0xF, sides and 0x7F),
            right = edge(styles shr 4 and 0xF, sides shr 7 and 0x7F),
            top = edge(styles shr 8 and 0xF, more and 0x7F),
            bottom = edge(styles shr 12 and 0xF, more shr 7 and 0x7F),
            align = when (align and 0x7) {
                1, 4 -> "left"
                2, 6, 7 -> "center"
                3 -> "right"
                5 -> "justify"
                else -> null
            },
            valign = when (align shr 4 and 0x7) {
                0 -> "top"
                1, 3, 4 -> "middle"
                else -> null
            },
            wrap = align and 0x08 != 0,
            indent = xf[8].toInt() and 0x0F,
        )
    }

    private val EDGES = listOf(
        "none", "thin", "medium", "dashed", "dotted", "thick", "double", "hair",
        "mediumDashed", "dashDot", "mediumDashDot", "dashDotDot", "mediumDashDotDot", "slantDashDot",
    )

    private fun records(stream: ByteArray): List<Record> {
        val out = ArrayList<Record>()
        var at = 0
        while (at + 4 <= stream.size) {
            val type = u16(stream, at)
            val length = u16(stream, at + 2)
            val end = minOf(stream.size, at + 4 + length)
            out += Record(type, stream.copyOfRange(at + 4, end), at)
            at = end
        }
        return out
    }

    /** A string of [count] characters whose flags byte stands at [flags]; its text and where it ends. */
    private fun unicode(data: ByteArray, @Suppress("UNUSED_PARAMETER") lengthAt: Int, count: Int, flags: Int): Pair<String, Int> {
        val wide = (data.getOrElse(flags) { 0 }.toInt() and 0x01) != 0
        val from = flags + 1
        val size = if (wide) count * 2 else count
        val end = minOf(data.size, from + size)
        val text = if (wide) String(data, from, end - from, Charsets.UTF_16LE) else String(data, from, end - from, Charsets.ISO_8859_1)
        return text to end
    }

    // The shared strings, which may run on into CONTINUE records, where each part of a string has a flags byte of its own.
    private fun sst(parts: List<ByteArray>): List<String> {
        var part = 0
        var at = 8
        val count = u32(parts[0], 4)
        fun data() = parts[part]
        fun ensure() {
            while (part < parts.size && at >= data().size) {
                part++
                at = 0
            }
        }
        fun byte(): Int {
            ensure()
            if (part >= parts.size) return 0
            return data()[at++].toInt() and 0xFF
        }
        fun skip(count: Int) {
            var left = count
            while (left > 0 && part < parts.size) {
                ensure()
                if (part >= parts.size) break
                val step = minOf(left, data().size - at)
                at += step
                left -= step
            }
        }
        val out = ArrayList<String>(minOf(count, 1_000_000).coerceAtLeast(0))
        repeat(count.coerceIn(0, 1_000_000)) {
            ensure()
            if (part >= parts.size) return out
            val cch = byte() or (byte() shl 8)
            val flags = byte()
            var wide = flags and 0x01 != 0
            val runs = if (flags and 0x08 != 0) byte() or (byte() shl 8) else 0
            val ext = if (flags and 0x04 != 0) byte() or (byte() shl 8) or (byte() shl 16) or (byte() shl 24) else 0
            val text = StringBuilder(cch)
            while (text.length < cch && part < parts.size) {
                if (at >= data().size) {
                    // A string cut by a CONTINUE goes on with a flags byte that says its width there.
                    part++
                    at = 0
                    if (part >= parts.size) break
                    wide = (byte() and 0x01) != 0
                    continue
                }
                if (wide) {
                    if (at + 1 >= data().size) {
                        at = data().size
                        continue
                    }
                    text.append(((data()[at].toInt() and 0xFF) or ((data()[at + 1].toInt() and 0xFF) shl 8)).toChar())
                    at += 2
                } else {
                    text.append((data()[at].toInt() and 0xFF).toChar())
                    at++
                }
            }
            skip(runs * 4 + ext)
            out += text.toString()
        }
        return out
    }

    private fun rk(rk: Int): Double {
        val value = if (rk and 0x02 != 0) (rk shr 2).toDouble() else java.lang.Double.longBitsToDouble((rk and -4).toLong() shl 32)
        return if (rk and 0x01 != 0) value / 100 else value
    }

    private fun error(code: Int) = when (code) {
        0x00 -> "#NULL!"
        0x07 -> "#DIV/0!"
        0x0F -> "#VALUE!"
        0x17 -> "#REF!"
        0x1D -> "#NAME?"
        0x24 -> "#NUM!"
        0x2A -> "#N/A"
        else -> "#ERR"
    }
}
