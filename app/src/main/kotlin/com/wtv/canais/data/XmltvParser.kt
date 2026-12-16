package com.wtv.canais.data

import com.wtv.canais.model.EpgProgram
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.Reader
import java.io.StringReader
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.SAXParserFactory

data class XmltvIndex(
    val byChannelId: Map<String, List<EpgProgram>>,
    val byDisplayName: Map<String, List<EpgProgram>>
) {
    fun findForChannel(epgId: String, channelName: String): List<EpgProgram> {
        val normId = XmltvParser.normalizeLookupKey(epgId)
        if (normId.isNotBlank() && !normId.startsWith("m3u")) {
            byChannelId[normId]?.takeIf { it.isNotEmpty() }?.let { return it }
            byDisplayName[normId]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val normName = XmltvParser.normalizeLookupKey(channelName)
        if (normName.isNotBlank()) {
            byDisplayName[normName]?.takeIf { it.isNotEmpty() }?.let { return it }
            byChannelId[normName]?.takeIf { it.isNotEmpty() }?.let { return it }

            val strippedName = XmltvParser.stripQualityTags(normName)
            if (strippedName != normName && strippedName.length >= 3) {
                byDisplayName[strippedName]?.takeIf { it.isNotEmpty() }?.let { return it }
                byChannelId[strippedName]?.takeIf { it.isNotEmpty() }?.let { return it }
            }

            // Partial match across both display names and channel IDs
            val candidate = findBestMatch(byDisplayName, normName, strippedName)
                ?: findBestMatch(byChannelId, normName, strippedName)
            if (candidate != null) return candidate
        }
        return emptyList()
    }

    private fun findBestMatch(
        map: Map<String, List<EpgProgram>>,
        normName: String,
        strippedName: String
    ): List<EpgProgram>? {
        val target = if (strippedName.length >= 3) strippedName else normName
        if (target.length < 3) return null
        return map.entries.firstOrNull { (k, list) ->
            if (list.isEmpty() || k.length < 3) return@firstOrNull false
            val ks = XmltvParser.stripQualityTags(k)
            k == target || ks == target ||
                (target.length >= 4 && ks.contains(target)) ||
                (ks.length >= 4 && target.contains(ks))
        }?.value
    }
}

object XmltvParser {

    fun parse(
        xmlText: String,
        minEndMs: Long = 0L,
        maxStartMs: Long = Long.MAX_VALUE
    ): XmltvIndex = parse(InputSource(StringReader(xmlText)), minEndMs, maxStartMs)

    fun parseStream(
        inputStream: InputStream,
        minEndMs: Long = 0L,
        maxStartMs: Long = Long.MAX_VALUE
    ): XmltvIndex = parse(InputSource(inputStream), minEndMs, maxStartMs)

    fun parseReader(
        reader: Reader,
        minEndMs: Long = 0L,
        maxStartMs: Long = Long.MAX_VALUE
    ): XmltvIndex = parse(InputSource(reader), minEndMs, maxStartMs)

    private fun parse(
        source: InputSource,
        minEndMs: Long,
        maxStartMs: Long
    ): XmltvIndex {
        val channelNames = HashMap<String, MutableList<String>>()
        val programsByChan = HashMap<String, MutableList<EpgProgram>>()

        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
        }
        val saxParser = factory.newSAXParser()
        val handler = object : DefaultHandler() {
            private var inChannel = false
            private var currentChannelDefId = ""
            private var inDisplayName = false

            private var inProgramme = false
            private var progChannel = ""
            private var progStart = 0L
            private var progStop = 0L
            private var inTitle = false
            private var inDesc = false
            private val textBuf = StringBuilder()
            private var titleVal = ""
            private var descVal = ""
            private var counter = 0

            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes?) {
                val tag = (qName.ifBlank { localName ?: "" }).lowercase(Locale.ROOT)
                when (tag) {
                    "channel" -> {
                        inChannel = true
                        currentChannelDefId = normalizeLookupKey(attrs?.getValue("id").orEmpty())
                    }
                    "display-name" -> if (inChannel) {
                        inDisplayName = true
                        textBuf.setLength(0)
                    }
                    "programme" -> {
                        inProgramme = true
                        progChannel = normalizeLookupKey(attrs?.getValue("channel").orEmpty())
                        progStart = parseXmltvTime(attrs?.getValue("start").orEmpty())
                        progStop = parseXmltvTime(attrs?.getValue("stop").orEmpty())
                        titleVal = ""
                        descVal = ""
                    }
                    "title" -> if (inProgramme) {
                        inTitle = true
                        textBuf.setLength(0)
                    }
                    "desc" -> if (inProgramme) {
                        inDesc = true
                        textBuf.setLength(0)
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inDisplayName || inTitle || inDesc) {
                    textBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                val tag = (qName.ifBlank { localName ?: "" }).lowercase(Locale.ROOT)
                when (tag) {
                    "display-name" -> if (inDisplayName) {
                        val dn = normalizeLookupKey(textBuf.toString())
                        if (currentChannelDefId.isNotBlank() && dn.isNotBlank()) {
                            channelNames.getOrPut(currentChannelDefId) { mutableListOf() }.add(dn)
                        }
                        inDisplayName = false
                    }
                    "channel" -> {
                        inChannel = false
                        currentChannelDefId = ""
                    }
                    "title" -> if (inTitle) {
                        titleVal = textBuf.toString().trim()
                        inTitle = false
                    }
                    "desc" -> if (inDesc) {
                        descVal = textBuf.toString().trim()
                        inDesc = false
                    }
                    "programme" -> {
                        if (inProgramme && progChannel.isNotBlank() && progStart > 0 && progStop > progStart && titleVal.isNotBlank()) {
                            if (progStop >= minEndMs && progStart <= maxStartMs) {
                                counter++
                                programsByChan.getOrPut(progChannel) { mutableListOf() }.add(
                                    EpgProgram(
                                        id = "xml_${progChannel}_$counter",
                                        channelId = progChannel,
                                        title = titleVal,
                                        description = descVal,
                                        startMs = progStart,
                                        endMs = progStop
                                    )
                                )
                            }
                        }
                        inProgramme = false
                    }
                }
            }
        }

        runCatching { saxParser.parse(source, handler) }

        val sortedById = HashMap<String, List<EpgProgram>>(programsByChan.size)
        val byName = HashMap<String, List<EpgProgram>>()
        for ((cid, list) in programsByChan) {
            val sorted = list.sortedBy { it.startMs }
            sortedById[cid] = sorted
            channelNames[cid]?.forEach { dn ->
                byName.putIfAbsent(dn, sorted)
            }
        }
        return XmltvIndex(sortedById, byName)
    }

    fun parseXmltvTime(raw: String): Long {
        val s = raw.trim()
        if (s.isEmpty()) return 0L
        return runCatching {
            val parts = s.split(Regex("""\s+"""), limit = 2)
            val datePart = parts[0].replace(Regex("""[^0-9]"""), "").take(14)
            if (datePart.length < 12) return 0L
            val padded = datePart.padEnd(14, '0')
            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            if (parts.size == 2 && parts[1].matches(Regex("""[+-]\d{4}"""))) {
                fmt.timeZone = TimeZone.getTimeZone("GMT${parts[1]}")
            } else {
                fmt.timeZone = TimeZone.getDefault()
            }
            fmt.parse(padded)?.time ?: 0L
        }.getOrDefault(0L)
    }

    private val qualitySuffixRegex = Regex("""(h265|h264|hevc|uhd|fhd|hd|sd|4k)+$""")

    fun stripQualityTags(normKey: String): String {
        val stripped = normKey.replace(qualitySuffixRegex, "")
        return if (stripped.length >= 3) stripped else normKey
    }

    fun normalizeLookupKey(raw: String): String {
        val noAccents = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
        return noAccents
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]"""), "")
            .trim()
    }
}
