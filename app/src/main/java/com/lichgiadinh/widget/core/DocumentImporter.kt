package com.lichgiadinh.widget.core

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Zero-dependency importer for Word (.docx), Excel (.xlsx), CSV (.csv), and Text (.txt) files.
 * Works purely with standard JDK Zip + DOM XML parsers.
 */
object DocumentImporter {

    private val DATE_SLASH_REGEX = Regex("""\b(\d{1,2})[/\-.](\d{1,2})(?:[/\-.](\d{2,4}))?\b""")
    private val DATE_TEXT_REGEX = Regex("""(?i)\bng[aà]y\s*(\d{1,2})\s*th[aá]ng\s*(\d{1,2})\b""")
    private val HEADER_KEYWORDS = listOf("stt", "họ tên", "ho ten", "tên ngày giỗ", "ten ngay gio", "ngày giỗ", "ngay gio", "loại lịch", "loai lich", "ghi chú", "ghi chu")

    fun importFromStream(inputStream: InputStream, fileName: String): List<MemorialEvent> {
        val lower = fileName.lowercase(Locale.ROOT)
        val bytes = inputStream.readBytes()
        return when {
            lower.endsWith(".xlsx") -> parseXlsx(bytes)
            lower.endsWith(".docx") -> parseDocx(bytes)
            else -> parseDelimitedText(String(bytes, StandardCharsets.UTF_8))
        }
    }

    fun parseXlsx(bytes: ByteArray): List<MemorialEvent> {
        var sharedStringsXml: ByteArray? = null
        val sheetEntries = mutableListOf<Pair<String, ByteArray>>()

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase(Locale.ROOT)
                if (!entry.isDirectory) {
                    if (name == "xl/sharedstrings.xml") {
                        sharedStringsXml = zis.readBytes()
                    } else if (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")) {
                        sheetEntries.add(name to zis.readBytes())
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()
        val firstSheet = sheetEntries.sortedBy { it.first }.firstOrNull()?.second ?: return emptyList()
        val rows = parseXlsxSheet(firstSheet, sharedStrings)
        return rows.mapNotNull { parseRowCells(it) }
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val doc = newXmlDoc(xmlBytes)
        val siNodes = doc.getElementsByTagName("si")
        val list = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val si = siNodes.item(i) as? Element ?: continue
            val tNodes = si.getElementsByTagName("t")
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                sb.append(tNodes.item(j).textContent ?: "")
            }
            list.add(sb.toString().trim())
        }
        return list
    }

    private fun parseXlsxSheet(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val doc = newXmlDoc(xmlBytes)
        val rowNodes = doc.getElementsByTagName("row")
        val result = mutableListOf<List<String>>()
        for (i in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(i) as? Element ?: continue
            val cellsMap = sortedMapOf<Int, String>()
            val children = rowEl.childNodes
            for (j in 0 until children.length) {
                val node = children.item(j)
                if (node.nodeType != Node.ELEMENT_NODE) continue
                val cEl = node as Element
                if (cEl.tagName.substringAfter(':') != "c") continue

                val ref = cEl.getAttribute("r")
                val colIdx = columnIndexFromRef(ref, cellsMap.size)
                val type = cEl.getAttribute("t")
                val rawValue = when (type) {
                    "s" -> {
                        val idx = firstChildText(cEl, "v")?.toIntOrNull()
                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                    }
                    "inlineStr" -> {
                        val isEl = firstChildElement(cEl, "is")
                        isEl?.textContent?.trim() ?: ""
                    }
                    "str", "b", "e" -> firstChildText(cEl, "v") ?: ""
                    else -> {
                        val numText = firstChildText(cEl, "v") ?: ""
                        convertExcelSerialIfDate(numText)
                    }
                }
                cellsMap[colIdx] = rawValue.trim()
            }
            if (cellsMap.isNotEmpty()) {
                val maxCol = cellsMap.keys.max()
                val rowList = (0..maxCol).map { cellsMap[it] ?: "" }
                if (rowList.any { it.isNotBlank() }) {
                    result.add(rowList)
                }
            }
        }
        return result
    }

    private fun columnIndexFromRef(ref: String, fallback: Int): Int {
        if (ref.isBlank()) return fallback
        val letters = ref.takeWhile { it.isLetter() }.uppercase(Locale.ROOT)
        if (letters.isEmpty()) return fallback
        var col = 0
        for (ch in letters) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return (col - 1).coerceAtLeast(0)
    }

    /**
     * Excel stores dates as serial days since 1899-12-30 (typically > 20000 for 1954+).
     */
    private fun convertExcelSerialIfDate(value: String): String {
        val dbl = value.toDoubleOrNull() ?: return value
        if (dbl in 20000.0..80000.0) {
            val days = dbl.toInt()
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, days)
            }
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val m = cal.get(Calendar.MONTH) + 1
            return "$d/$m"
        }
        return if (dbl == dbl.toLong().toDouble()) dbl.toLong().toString() else value
    }

    fun parseDocx(bytes: ByteArray): List<MemorialEvent> {
        var docXml: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.equals("word/document.xml", ignoreCase = true)) {
                    docXml = zis.readBytes()
                    break
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val xml = docXml ?: return emptyList()
        val doc = newXmlDoc(xml)
        val events = mutableListOf<MemorialEvent>()

        val bodyNodes = doc.getElementsByTagNameNS("*", "body")
        val body = if (bodyNodes.length > 0) bodyNodes.item(0) else doc.documentElement
        val children = body.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val el = node as Element
            when (el.localName ?: el.tagName.substringAfter(':')) {
                "tbl" -> {
                    val trNodes = el.getElementsByTagNameNS("*", "tr")
                    for (r in 0 until trNodes.length) {
                        val tr = trNodes.item(r) as? Element ?: continue
                        val tcNodes = tr.getElementsByTagNameNS("*", "tc")
                        val cells = mutableListOf<String>()
                        for (c in 0 until tcNodes.length) {
                            val tc = tcNodes.item(c) as? Element ?: continue
                            cells.add(extractWordParagraphsText(tc))
                        }
                        parseRowCells(cells)?.let { events.add(it) }
                    }
                }
                "p" -> {
                    val line = extractWordText(el)
                    if (line.isNotBlank()) {
                        parseFreeTextLine(line)?.let { events.add(it) }
                    }
                }
            }
        }
        return events
    }

    private fun extractWordParagraphsText(container: Element): String {
        val pNodes = container.getElementsByTagNameNS("*", "p")
        val parts = mutableListOf<String>()
        for (i in 0 until pNodes.length) {
            val p = pNodes.item(i) as? Element ?: continue
            val text = extractWordText(p)
            if (text.isNotBlank()) parts.add(text)
        }
        return parts.joinToString(" ").trim()
    }

    private fun extractWordText(pElement: Element): String {
        val tNodes = pElement.getElementsByTagNameNS("*", "t")
        val sb = StringBuilder()
        for (i in 0 until tNodes.length) {
            sb.append(tNodes.item(i).textContent ?: "")
        }
        return sb.toString().trim()
    }

    fun parseDelimitedText(text: String): List<MemorialEvent> {
        val cleaned = text.removePrefix("\uFEFF")
        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotBlank() }
        val result = mutableListOf<MemorialEvent>()
        for (line in lines) {
            val cells = when {
                line.contains('\t') -> line.split('\t')
                line.contains(';') -> line.split(';')
                line.contains('|') -> line.split('|')
                line.contains(',') -> splitCsvLine(line)
                else -> listOf(line)
            }.map { it.trim().trim('"') }

            val parsed = if (cells.size >= 2) parseRowCells(cells) else parseFreeTextLine(line)
            if (parsed != null) result.add(parsed)
        }
        return result
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    out.add(cur.toString())
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        out.add(cur.toString())
        return out
    }

    internal fun parseRowCells(rawCells: List<String>): MemorialEvent? {
        val cells = rawCells.map { it.trim() }.filter { it.isNotEmpty() }
        if (cells.isEmpty()) return null

        val joinedLower = cells.joinToString(" ").lowercase(Locale.ROOT)
        if (HEADER_KEYWORDS.count { joinedLower.contains(it) } >= 2) return null
        if (cells.size == 1) return parseFreeTextLine(cells[0])

        // Drop leading STT index column if strictly numeric (e.g., "1", "2") and followed by non-date text
        val working = if (cells.size >= 3 && cells[0].toIntOrNull() != null && cells[0].toInt() in 1..500 &&
            cells[1].toIntOrNull() == null && !DATE_SLASH_REGEX.containsMatchIn(cells[0])
        ) {
            cells.drop(1)
        } else {
            cells
        }

        // Case A: One cell has dd/MM or dd-MM or "ngày X tháng Y"
        var day: Int? = null
        var month: Int? = null
        var dateCellIdx = -1

        for (i in working.indices) {
            val dm = extractDayMonth(working[i])
            if (dm != null) {
                day = dm.first
                month = dm.second
                dateCellIdx = i
                break
            }
        }

        // Case B: Two adjacent integer cells representing Day and Month
        var monthCellIdx = -1
        if (day == null && working.size >= 3) {
            for (i in 0 until working.size - 1) {
                val d = working[i].toIntOrNull()
                val m = working[i + 1].toIntOrNull()
                if (d != null && m != null && d in 1..31 && m in 1..12) {
                    day = d
                    month = m
                    dateCellIdx = i
                    monthCellIdx = i + 1
                    break
                }
            }
        }

        if (day == null || month == null) {
            return parseFreeTextLine(working.joinToString(" "))
        }

        var isLunar = true
        var category: EventCategory? = null
        val nameParts = mutableListOf<String>()
        val noteParts = mutableListOf<String>()

        for (i in working.indices) {
            if (i == dateCellIdx || i == monthCellIdx) {
                // Check if date cell itself contains explicit dương/âm marker
                detectLunarFlag(working[i])?.let { isLunar = it }
                continue
            }
            val cell = working[i]
            val catWord = parseCategoryWord(cell)
            if (catWord != null) {
                category = catWord
                continue
            }
            val flag = detectLunarFlag(cell)
            if (flag != null && cell.length <= 18) {
                isLunar = flag
                continue
            }
            if (flag != null) isLunar = flag

            if (nameParts.isEmpty()) {
                nameParts.add(cleanMemorialTitle(cell))
            } else {
                noteParts.add(cell)
            }
        }

        var name = nameParts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val explicitCalendar = working.any { detectLunarFlag(it) != null }
        val finalCategory = category ?: detectCategoryFromText(name)
        if (finalCategory == EventCategory.SINH_NHAT) {
            name = stripBirthdayPrefix(name)
            if (!explicitCalendar) isLunar = false
        }
        return MemorialEvent(
            name = name,
            day = day,
            month = month,
            isLunar = isLunar,
            note = noteParts.joinToString(" • ").trim(),
            category = finalCategory
        )
    }

    private fun parseCategoryWord(cell: String): EventCategory? {
        return when (cell.trim().lowercase(Locale.ROOT)) {
            "giỗ", "gio" -> EventCategory.GIO
            "sinh nhật", "sinh nhat", "sn" -> EventCategory.SINH_NHAT
            "khác", "khac" -> EventCategory.KHAC
            else -> null
        }
    }

    private fun detectCategoryFromText(text: String): EventCategory {
        val l = text.lowercase(Locale.ROOT)
        return when {
            l.contains("sinh nhật") || l.contains("sinh nhat") || Regex("""^sn\s""").containsMatchIn(l) ->
                EventCategory.SINH_NHAT
            l.contains("giỗ") || l.contains("gio ") -> EventCategory.GIO
            else -> EventCategory.GIO
        }
    }

    private fun stripBirthdayPrefix(name: String): String =
        name.replace(Regex("""(?i)^\s*(sinh nhật|sinh nhat|sn)\s+"""), "").trim().ifBlank { name }

    internal fun parseFreeTextLine(line: String): MemorialEvent? {
        val trimmed = line.trim()
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (HEADER_KEYWORDS.count { lower.contains(it) } >= 2) return null

        val matchSlash = DATE_SLASH_REGEX.find(trimmed)
        val matchText = if (matchSlash == null) DATE_TEXT_REGEX.find(trimmed) else null

        val day: Int
        val month: Int
        val rangeToRemove: IntRange
        when {
            matchSlash != null -> {
                day = matchSlash.groupValues[1].toIntOrNull() ?: return null
                month = matchSlash.groupValues[2].toIntOrNull() ?: return null
                rangeToRemove = matchSlash.range
            }
            matchText != null -> {
                day = matchText.groupValues[1].toIntOrNull() ?: return null
                month = matchText.groupValues[2].toIntOrNull() ?: return null
                rangeToRemove = matchText.range
            }
            else -> return null
        }

        if (day !in 1..31 || month !in 1..12) return null
        val lunarFlag = detectLunarFlag(trimmed)

        val withoutDate = (trimmed.substring(0, rangeToRemove.first) + " " +
            trimmed.substring(rangeToRemove.last + 1))
        var name = cleanMemorialTitle(withoutDate)
        if (name.isBlank()) return null

        val category = detectCategoryFromText(name)
        if (category == EventCategory.SINH_NHAT) name = stripBirthdayPrefix(name)

        return MemorialEvent(
            name = name,
            day = day,
            month = month,
            isLunar = lunarFlag ?: (category != EventCategory.SINH_NHAT),
            note = "",
            category = category
        )
    }

    private fun extractDayMonth(cell: String): Pair<Int, Int>? {
        DATE_SLASH_REGEX.find(cell)?.let {
            val d = it.groupValues[1].toIntOrNull()
            val m = it.groupValues[2].toIntOrNull()
            if (d != null && m != null && d in 1..31 && m in 1..12) return d to m
        }
        DATE_TEXT_REGEX.find(cell)?.let {
            val d = it.groupValues[1].toIntOrNull()
            val m = it.groupValues[2].toIntOrNull()
            if (d != null && m != null && d in 1..31 && m in 1..12) return d to m
        }
        return null
    }

    private fun detectLunarFlag(text: String): Boolean? {
        val l = text.lowercase(Locale.ROOT)
        val solar = Regex("""dương\s+lịch|duong\s+lich|(?<![\p{L}])dl(?![\p{L}])""")
        val lunar = Regex("""(?<![\p{L}])âm(?![\p{L}])|am\s+lich|(?<![\p{L}])(al|âl)(?![\p{L}])""")
        return when {
            solar.containsMatchIn(l) -> false
            lunar.containsMatchIn(l) -> true
            else -> null
        }
    }

    private fun cleanMemorialTitle(raw: String): String {
        return raw
            .replace(Regex("""(?iu)(?<![\p{L}])(âm\s+lịch|am\s+lich|dương\s+lịch|duong\s+lich|âl|al|dl)(?![\p{L}])"""), "")
            .replace(Regex("""(?iu)(?<![\p{L}])âm(?![\p{L}])"""), "")
            .replace(Regex("""^[\s\-–—:|•.,()\[\]]+"""), "")
            .replace(Regex("""[\s\-–—:|•.,()\[\]]+$"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    private fun newXmlDoc(bytes: ByteArray) =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(ByteArrayInputStream(bytes))

    private fun firstChildElement(parent: Element, localName: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val e = n as Element
                if ((e.localName ?: e.tagName.substringAfter(':')) == localName) return e
            }
        }
        return null
    }

    private fun firstChildText(parent: Element, localName: String): String? =
        firstChildElement(parent, localName)?.textContent?.trim()

    /** Xuất toàn bộ Ngày đặc biệt ra CSV (mở bằng Excel, sửa rồi nhập lại). */
    fun buildCsv(list: List<MemorialEvent>): String {
        fun q(s: String) = if (s.contains(',') || s.contains('"')) "\"" + s.replace("\"", "\"\"") + "\"" else s
        val sb = StringBuilder("\uFEFF")
        sb.append("STT,Tên,Ngày/Tháng,Loại lịch,Nhóm,Ghi chú\n")
        list.forEachIndexed { i, e ->
            sb.append(i + 1).append(',')
                .append(q(e.name)).append(',')
                .append(String.format(Locale.US, "%02d/%02d", e.day, e.month)).append(',')
                .append(if (e.isLunar) "Âm lịch" else "Dương lịch").append(',')
                .append(e.category.label).append(',')
                .append(q(e.note)).append('\n')
        }
        return sb.toString()
    }

    fun buildSampleCsv(): String {
        return "\uFEFF" + listOf(
            "STT,Tên ngày giỗ,Ngày/Tháng,Loại lịch,Ghi chú",
            "1,Giỗ Ông Nội,22/10,Âm lịch,Chuẩn bị trước 1 ngày",
            "2,Giỗ Bà Nội,05/03,Âm lịch,Nhà bác Hai",
            "3,Kỷ niệm gia đình,15/08,Dương lịch,Họp mặt"
        ).joinToString("\n")
    }
}
