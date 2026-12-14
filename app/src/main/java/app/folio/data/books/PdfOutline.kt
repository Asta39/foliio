package app.folio.data.books

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Inflater

/** One entry of a PDF's own contents list (its "bookmarks" or outline). */
data class OutlineItem(val title: String, val pageIndex: Int?, val level: Int)

/**
 * Reads the outline of a PDF. Android's renderer draws pages but can't read the outline, and the
 * usual library for it (PDFium) is only published on JitPack and adds native code to every build,
 * so this reads just the parts of the file format the outline needs:
 * cross-reference tables and streams, object streams, the page tree and named destinations.
 *
 * Anything unexpected (damage, encryption, an exotic encoding) makes it return an empty list
 * rather than throw: the reader then shows page thumbnails instead.
 */
object PdfOutline {
    private const val MAX_ITEMS = 5000

    fun read(file: File): List<OutlineItem> = runCatching {
        RandomAccessFile(file, "r").use { Reader(it).outline() }
    }.getOrDefault(emptyList())

    // ---- objects ---------------------------------------------------------------------------

    private data class Ref(val num: Int, val gen: Int)
    private data class Name(val value: String)
    private class Str(val bytes: ByteArray)
    private class Stream(val dict: Map<String, Any?>, val raw: ByteArray)
    private object Keyword

    private class Reader(private val file: RandomAccessFile) {
        /** Object number → byte offset (type 1) or (object stream number, index) (type 2). */
        private val offsets = HashMap<Int, Long>()
        private val inStream = HashMap<Int, Pair<Int, Int>>()
        private val objectStreams = HashMap<Int, Map<Int, Any?>>()
        private var trailer: Map<String, Any?> = emptyMap()

        fun outline(): List<OutlineItem> {
            readXref()
            if (trailer["Encrypt"] != null) return emptyList() // titles would be encrypted
            val root = dict(trailer["Root"]) ?: return emptyList()
            val pages = HashMap<Ref, Int>()
            collectPages(root["Pages"], pages, HashSet())
            val outlines = dict(root["Outlines"]) ?: return emptyList()
            val out = ArrayList<OutlineItem>()
            walk(outlines["First"], 0, root, pages, out, HashSet())
            return out
        }

        private fun walk(first: Any?, level: Int, root: Map<String, Any?>, pages: Map<Ref, Int>, out: MutableList<OutlineItem>, seen: MutableSet<Ref>) {
            var node = first
            while (node is Ref && seen.add(node) && out.size < MAX_ITEMS && level < 32) {
                val item = dict(node) ?: return
                val title = text(resolve(item["Title"]))?.trim().orEmpty()
                val dest = item["Dest"] ?: dict(item["A"])?.takeIf { (it["S"] as? Name)?.value == "GoTo" }?.get("D")
                if (title.isNotEmpty()) out += OutlineItem(title, pageOf(dest, root, pages), level)
                walk(item["First"], level + 1, root, pages, out, seen)
                node = item["Next"]
            }
        }

        private fun pageOf(dest: Any?, root: Map<String, Any?>, pages: Map<Ref, Int>): Int? {
            var d = resolve(dest)
            if (d is Name || d is Str) d = named(d, root)
            if (d is Map<*, *>) d = resolve(d["D"]) // a named destination can be a dict holding the array
            val target = (d as? List<*>)?.firstOrNull() ?: return null
            return when (target) {
                is Ref -> pages[target]
                is Number -> target.toInt() // only valid for remote documents, but some writers use it
                else -> null
            }
        }

        /** Named destinations: the old /Dests dictionary, or the /Names /Dests name tree. */
        private fun named(name: Any, root: Map<String, Any?>): Any? {
            val key = when (name) { is Name -> name.value; is Str -> String(name.bytes, Charsets.ISO_8859_1); else -> return null }
            dict(root["Dests"])?.get(key)?.let { return resolve(it) }
            val tree = dict(dict(root["Names"])?.get("Dests")) ?: return null
            return lookupNameTree(tree, key, 0)
        }

        private fun lookupNameTree(node: Map<String, Any?>, key: String, depth: Int): Any? {
            if (depth > 32) return null
            (resolve(node["Names"]) as? List<*>)?.let { names ->
                for (i in 0 until names.size - 1 step 2) {
                    val k = (resolve(names[i]) as? Str)?.let { String(it.bytes, Charsets.ISO_8859_1) }
                    if (k == key) return resolve(names[i + 1])
                }
            }
            (resolve(node["Kids"]) as? List<*>)?.forEach { kid ->
                val child = dict(kid) ?: return@forEach
                val limits = resolve(child["Limits"]) as? List<*>
                if (limits != null && limits.size == 2) {
                    val lo = (resolve(limits[0]) as? Str)?.let { String(it.bytes, Charsets.ISO_8859_1) }
                    val hi = (resolve(limits[1]) as? Str)?.let { String(it.bytes, Charsets.ISO_8859_1) }
                    if (lo != null && hi != null && (key < lo || key > hi)) return@forEach
                }
                lookupNameTree(child, key, depth + 1)?.let { return it }
            }
            return null
        }

        private fun collectPages(node: Any?, pages: MutableMap<Ref, Int>, seen: MutableSet<Ref>) {
            if (node !is Ref || !seen.add(node)) return
            val d = dict(node) ?: return
            val kids = resolve(d["Kids"]) as? List<*>
            if ((d["Type"] as? Name)?.value == "Pages" || kids != null) kids?.forEach { collectPages(it, pages, seen) }
            else pages[node] = pages.size
        }

        // ---- cross-reference ---------------------------------------------------------------

        private fun readXref() {
            val len = file.length()
            val tailSize = minOf(len, 2048L).toInt()
            val tail = String(bytesAt(len - tailSize, tailSize), Charsets.ISO_8859_1)
            val at = tail.lastIndexOf("startxref").takeIf { it >= 0 } ?: error("no startxref")
            var next: Long? = Regex("""startxref\s+(\d+)""").find(tail, at)!!.groupValues[1].toLong()
            val visited = HashSet<Long>()
            while (next != null && visited.add(next)) {
                val section = readSection(next)
                if (trailer.isEmpty()) trailer = section
                // A hybrid file points from its classic table to an xref stream as well.
                (section["XRefStm"] as? Number)?.let { readSection(it.toLong()) }
                next = (section["Prev"] as? Number)?.toLong()
            }
        }

        /** Reads one table or stream; entries already known (from a newer section) win. */
        private fun readSection(offset: Long): Map<String, Any?> {
            val lexer = Lexer(this, offset)
            val first = lexer.peekWord()
            if (first == "xref") {
                lexer.word()
                while (true) {
                    val w = lexer.peekWord()
                    if (w == "trailer") { lexer.word(); break }
                    val start = lexer.word().toInt()
                    val count = lexer.word().toInt()
                    for (i in 0 until count) {
                        val off = lexer.word().toLong(); lexer.word(); val kind = lexer.word()
                        val num = start + i
                        if (kind == "n" && num !in offsets && num !in inStream) offsets[num] = off
                    }
                }
                @Suppress("UNCHECKED_CAST")
                return lexer.value() as Map<String, Any?>
            }
            val stream = parseIndirectAt(offset) as? Stream ?: error("bad xref")
            val d = stream.dict
            val w = (d["W"] as List<*>).map { (it as Number).toInt() }
            val data = decode(stream)
            val index = (d["Index"] as? List<*>)?.map { (it as Number).toInt() } ?: listOf(0, (d["Size"] as Number).toInt())
            var pos = 0
            for (s in index.indices step 2) {
                for (i in 0 until index[s + 1]) {
                    fun field(n: Int, default: Long): Long {
                        if (w[n] == 0) return default
                        var v = 0L
                        repeat(w[n]) { v = (v shl 8) or (data[pos++].toLong() and 0xFF) }
                        return v
                    }
                    val type = field(0, 1); val a = field(1, 0); val b = field(2, 0)
                    val num = index[s] + i
                    if (num in offsets || num in inStream) continue
                    when (type) {
                        1L -> offsets[num] = a
                        2L -> inStream[num] = a.toInt() to b.toInt()
                    }
                }
            }
            return d
        }

        // ---- object access -----------------------------------------------------------------

        private val cache = HashMap<Ref, Any?>()

        fun resolve(value: Any?, depth: Int = 0): Any? {
            if (value !is Ref || depth > 16) return value
            return resolve(cache.getOrPut(value) { load(value) }, depth + 1)
        }

        @Suppress("UNCHECKED_CAST")
        private fun dict(value: Any?): Map<String, Any?>? = when (val v = resolve(value)) {
            is Map<*, *> -> v as Map<String, Any?>
            is Stream -> v.dict
            else -> null
        }

        private fun load(ref: Ref): Any? {
            offsets[ref.num]?.let { return parseIndirectAt(it) }
            val (streamNum, _) = inStream[ref.num] ?: return null
            val objects = objectStreams.getOrPut(streamNum) {
                val s = resolve(Ref(streamNum, 0)) as? Stream ?: return null
                val data = decode(s)
                val n = (s.dict["N"] as Number).toInt()
                val first = (s.dict["First"] as Number).toInt()
                val header = Lexer.over(data, 0)
                val nums = (0 until n).map { header.word().toInt() to header.word().toInt() }
                nums.associate { (num, off) -> num to Lexer.over(data, first + off).value() }
            }
            return objects[ref.num]
        }

        private fun parseIndirectAt(offset: Long): Any? {
            val lexer = Lexer(this, offset)
            lexer.word(); lexer.word() // "n g"
            check(lexer.word() == "obj")
            val v = lexer.value()
            if (v is Map<*, *> && lexer.peekWord() == "stream") {
                lexer.skipStreamKeyword()
                @Suppress("UNCHECKED_CAST")
                val d = v as Map<String, Any?>
                val length = (resolve(d["Length"]) as Number).toInt()
                return Stream(d, bytesAt(lexer.position(), length))
            }
            return v
        }

        fun bytesAt(offset: Long, size: Int): ByteArray {
            val n = size.coerceAtMost((file.length() - offset).toInt()).coerceAtLeast(0)
            val buf = ByteArray(n)
            file.seek(offset); file.readFully(buf)
            return buf
        }

        private fun decode(stream: Stream): ByteArray {
            val filters = when (val f = resolve(stream.dict["Filter"])) {
                null -> emptyList()
                is Name -> listOf(f.value)
                is List<*> -> f.map { (resolve(it) as Name).value }
                else -> error("filter")
            }
            var data = stream.raw
            for (f in filters) {
                check(f == "FlateDecode") { "unsupported filter $f" }
                data = inflate(data)
            }
            val parms = (resolve(stream.dict["DecodeParms"]) as? Map<*, *>)
                ?: ((resolve(stream.dict["DecodeParms"]) as? List<*>)?.firstOrNull()?.let { resolve(it) } as? Map<*, *>)
            val predictor = (parms?.get("Predictor") as? Number)?.toInt() ?: 1
            if (predictor >= 10) data = unPng(data, (parms?.get("Columns") as? Number)?.toInt() ?: 1)
            return data
        }
    }

    internal fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val out = ByteArrayOutputStream(data.size * 4)
        val buf = ByteArray(16 * 1024)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(buf, 0, n)
        }
        inflater.end()
        return out.toByteArray()
    }

    /** PNG row filters, as used by xref streams (bytes per pixel 1). */
    internal fun unPng(data: ByteArray, columns: Int): ByteArray {
        val rowLen = columns + 1
        val rows = data.size / rowLen
        val out = ByteArray(rows * columns)
        for (r in 0 until rows) {
            val type = data[r * rowLen].toInt()
            for (c in 0 until columns) {
                val x = data[r * rowLen + 1 + c].toInt() and 0xFF
                val left = if (c > 0) out[r * columns + c - 1].toInt() and 0xFF else 0
                val up = if (r > 0) out[(r - 1) * columns + c].toInt() and 0xFF else 0
                val upLeft = if (r > 0 && c > 0) out[(r - 1) * columns + c - 1].toInt() and 0xFF else 0
                val v = when (type) {
                    0 -> x
                    1 -> x + left
                    2 -> x + up
                    3 -> x + (left + up) / 2
                    4 -> {
                        val p = left + up - upLeft
                        val pa = kotlin.math.abs(p - left); val pb = kotlin.math.abs(p - up); val pc = kotlin.math.abs(p - upLeft)
                        x + if (pa <= pb && pa <= pc) left else if (pb <= pc) up else upLeft
                    }
                    else -> error("png filter $type")
                }
                out[r * columns + c] = v.toByte()
            }
        }
        return out
    }

    /** Title strings: UTF-16 with a byte-order mark, UTF-8 with one, else PDFDocEncoding (≈ Latin-1). */
    private fun text(value: Any?): String? {
        val b = (value as? Str)?.bytes ?: return null
        return when {
            b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
            b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
            b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(b, 3, b.size - 3, Charsets.UTF_8)
            else -> pdfDocEncoding(b)
        }.replace(Regex("""[\u0000-\u001F\u007F-\u009F]+"""), " ")
    }

    /** PDFDocEncoding: Latin-1 except for accents in 0x18–0x1F and typographic marks in 0x80–0xA0. */
    private val PDF_DOC_HIGH = charArrayOf(
        '\u2022', '\u2020', '\u2021', '\u2026', '\u2014', '\u2013', '\u0192', '\u2044',
        '\u2039', '\u203A', '\u2212', '\u2030', '\u201E', '\u201C', '\u201D', '\u2018',
        '\u2019', '\u201A', '\u2122', '\uFB01', '\uFB02', '\u0141', '\u0152', '\u0160',
        '\u0178', '\u017D', '\u0131', '\u0142', '\u0153', '\u0161', '\u017E', '\uFFFD', '\u20AC',
    )
    private val PDF_DOC_LOW = charArrayOf('\u02D8', '\u02C7', '\u02C6', '\u02D9', '\u02DD', '\u02DB', '\u02DA', '\u02DC')

    internal fun pdfDocEncoding(bytes: ByteArray): String = buildString(bytes.size) {
        for (byte in bytes) {
            val c = byte.toInt() and 0xFF
            append(
                when (c) {
                    in 0x18..0x1F -> PDF_DOC_LOW[c - 0x18]
                    in 0x80..0xA0 -> PDF_DOC_HIGH[c - 0x80]
                    else -> c.toChar()
                },
            )
        }
    }

    // ---- lexer -----------------------------------------------------------------------------

    /** Reads PDF syntax from a file offset (through [Reader]) or from a decoded buffer. */
    private class Lexer private constructor(private val source: (Long, Int) -> ByteArray, start: Long, private val end: Long) {
        constructor(reader: Reader, offset: Long) : this({ o, n -> reader.bytesAt(o, n) }, offset, Long.MAX_VALUE)

        companion object {
            fun over(data: ByteArray, offset: Int) = Lexer(
                { o, n -> data.copyOfRange(o.toInt().coerceAtMost(data.size), (o + n).toInt().coerceAtMost(data.size)) },
                offset.toLong(), data.size.toLong(),
            )
        }

        private var bufStart = start
        private var buf = ByteArray(0)
        private var pos = start

        fun position() = pos

        private fun at(p: Long): Int {
            if (p >= end) return -1
            if (p < bufStart || p >= bufStart + buf.size) {
                bufStart = p; buf = source(p, 8192)
                if (buf.isEmpty()) return -1
            }
            return buf[(p - bufStart).toInt()].toInt() and 0xFF
        }

        private fun isWhite(c: Int) = c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32
        private fun isDelim(c: Int) = c in "()<>[]{}/%".map { it.code }

        private fun skipSpace() {
            while (true) {
                val c = at(pos)
                when {
                    c == -1 -> return
                    isWhite(c) -> pos++
                    c == '%'.code -> while (at(pos).let { it != -1 && it != 10 && it != 13 }) pos++
                    else -> return
                }
            }
        }

        fun word(): String {
            skipSpace()
            val sb = StringBuilder()
            while (true) {
                val c = at(pos)
                if (c == -1 || isWhite(c) || isDelim(c)) break
                sb.append(c.toChar()); pos++
            }
            if (sb.isEmpty()) error("expected a word at $pos")
            return sb.toString()
        }

        fun peekWord(): String { val p = pos; return runCatching { word() }.getOrDefault("").also { pos = p } }

        fun skipStreamKeyword() {
            word() // "stream"
            if (at(pos) == 13) pos++
            if (at(pos) == 10) pos++
        }

        fun value(): Any? {
            skipSpace()
            return when (val c = at(pos)) {
                '/'.code -> { pos++; Name(nameBody()) }
                '('.code -> Str(literal())
                '['.code -> {
                    pos++
                    val list = ArrayList<Any?>()
                    while (true) { skipSpace(); if (at(pos) == ']'.code) { pos++; break }; list += value() }
                    collapseRefs(list)
                }
                '<'.code -> if (at(pos + 1) == '<'.code) {
                    pos += 2
                    val map = LinkedHashMap<String, Any?>()
                    while (true) {
                        skipSpace()
                        if (at(pos) == '>'.code) { pos += 2; break }
                        check(at(pos) == '/'.code); pos++
                        val key = nameBody()
                        val items = ArrayList<Any?>()
                        items += value()
                        // "n g R" inside a dict: read ahead for a reference
                        val save = pos
                        skipSpace()
                        if (items[0] is Number && at(pos).let { it in '0'.code..'9'.code }) {
                            val g = runCatching { word() }.getOrNull()
                            skipSpace()
                            val r = runCatching { word() }.getOrNull()
                            if (g?.toIntOrNull() != null && r == "R") items[0] = Ref((items[0] as Number).toInt(), g.toInt()) else pos = save
                        } else pos = save
                        map[key] = items[0]
                    }
                    map
                } else Str(hex())
                -1 -> error("end of data")
                else -> {
                    val w = word()
                    when {
                        w == "true" -> true
                        w == "false" -> false
                        w == "null" -> null
                        w.toLongOrNull() != null -> w.toLong().let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
                        w.toDoubleOrNull() != null -> w.toDouble()
                        else -> Keyword
                    }
                }
            }
        }

        private fun collapseRefs(list: MutableList<Any?>): List<Any?> {
            val out = ArrayList<Any?>()
            var i = 0
            while (i < list.size) {
                val a = list[i]; val b = list.getOrNull(i + 1); val r = list.getOrNull(i + 2)
                if (a is Int && b is Int && r === Keyword) { out += Ref(a, b); i += 3 } else { out += a; i++ }
            }
            return out
        }

        private fun nameBody(): String {
            val sb = StringBuilder()
            while (true) {
                val c = at(pos)
                if (c == -1 || isWhite(c) || isDelim(c)) break
                if (c == '#'.code) {
                    val h = "${at(pos + 1).toChar()}${at(pos + 2).toChar()}".toIntOrNull(16)
                    if (h != null) { sb.append(h.toChar()); pos += 3; continue }
                }
                sb.append(c.toChar()); pos++
            }
            return sb.toString()
        }

        private fun literal(): ByteArray {
            pos++ // (
            val out = ByteArrayOutputStream()
            var depth = 1
            while (true) {
                val c = at(pos++)
                when (c) {
                    -1 -> break
                    '('.code -> { depth++; out.write(c) }
                    ')'.code -> { depth--; if (depth == 0) break; out.write(c) }
                    '\\'.code -> {
                        when (val e = at(pos++)) {
                            'n'.code -> out.write(10); 'r'.code -> out.write(13); 't'.code -> out.write(9)
                            'b'.code -> out.write(8); 'f'.code -> out.write(12)
                            13 -> if (at(pos) == 10) pos++
                            10 -> Unit
                            in '0'.code..'7'.code -> {
                                var v = e - '0'.code
                                repeat(2) { val d = at(pos); if (d in '0'.code..'7'.code) { v = v * 8 + (d - '0'.code); pos++ } }
                                out.write(v and 0xFF)
                            }
                            else -> out.write(e)
                        }
                    }
                    else -> out.write(c)
                }
            }
            return out.toByteArray()
        }

        private fun hex(): ByteArray {
            pos++ // <
            val digits = StringBuilder()
            while (true) {
                val c = at(pos++)
                if (c == -1 || c == '>'.code) break
                if (!isWhite(c)) digits.append(c.toChar())
            }
            if (digits.length % 2 == 1) digits.append('0')
            return ByteArray(digits.length / 2) { digits.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
    }
}
