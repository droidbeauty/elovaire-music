package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.io.InputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** Parses bounded DAV responses without retaining the XML document in memory. */
internal class WebDavMultistatusReader(
    private val requestedPath: String,
    private val resolvePath: (String) -> String?,
) : DefaultHandler2() {
    private val stack = ArrayList<String>()
    private val text = StringBuilder()
    private val entries = LinkedHashMap<String, NetworkFileEntry>()
    private var response: Response? = null
    private var propstat: Propstat? = null
    private var rootSeen = false
    private var responseCount = 0

    fun read(input: InputStream): List<NetworkFileEntry> {
        try {
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
            val reader = factory.newSAXParser().xmlReader
            reader.contentHandler = this
            reader.entityResolver = this
            reader.errorHandler = this
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", this)
            reader.parse(InputSource(input))
            if (!rootSeen || stack.isNotEmpty()) throw IOException("Invalid WebDAV multistatus root")
            return entries.values.toList()
        } catch (failure: SAXException) {
            throw IOException("Invalid WebDAV multistatus response", failure)
        } catch (failure: javax.xml.parsers.ParserConfigurationException) {
            throw IOException("Secure WebDAV XML parser unavailable", failure)
        }
    }

    override fun startDTD(name: String?, publicId: String?, systemId: String?) {
        throw SAXException("Document type declarations are not allowed")
    }

    override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
        throw SAXException("External entities are not allowed")
    }

    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
        val name = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfterLast(':')).lowercase(Locale.ROOT)
        stack.add(name)
        if (stack.size > MAX_DEPTH) throw SAXException("WebDAV XML nesting is too deep")
        if (stack.size == 1) {
            if (name != "multistatus") throw SAXException("Invalid WebDAV multistatus root")
            rootSeen = true
        }
        // response and propstat are set only for direct children of their parents.
        when (stack.size) {
            2 -> if (name == "response") {
                if (++responseCount > MAX_RESPONSES) throw SAXException("Too many WebDAV responses")
                response = Response()
            }
            3 -> if (response != null && name == "propstat") propstat = Propstat()
            5 -> if (stack[3] == "prop" && name == "resourcetype") propstat?.hasType = true
            6 -> if (stack[3] == "prop" && stack[4] == "resourcetype" && name == "collection") {
                propstat?.directory = true
            }
        }
        text.setLength(0)
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (text.length + length > MAX_TEXT) throw SAXException("WebDAV XML field is too long")
        text.append(ch, start, length)
    }

    override fun endElement(uri: String?, localName: String?, qName: String?) {
        val name = stack.last()
        when (stack.size) {
            2 -> if (name == "response") finishResponse()
            3 -> response?.let { item ->
                when (name) {
                    "href" -> if (item.href != null) item.invalid = true else item.href = text.toString().trim()
                    "status" -> {
                        val parsed = status(text.toString().trim())
                        if (item.hasStatus || parsed == null) item.invalid = true
                        item.hasStatus = true
                        item.status = parsed
                    }
                    "propstat" -> {
                        propstat?.let(item.properties::add)
                        propstat = null
                    }
                    else -> Unit
                }
            }
            4 -> if (name == "status") propstat?.let {
                val parsed = status(text.toString().trim())
                if (it.hasStatus || parsed == null) response?.invalid = true
                it.hasStatus = true
                it.status = parsed
            }
            5 -> if (stack[3] == "prop") propstat?.let { property ->
                val value = text.toString().trim()
                when (name) {
                    "getcontentlength" -> property.size = value.toLongOrNull()?.takeIf { it >= 0 }
                    "getlastmodified" -> property.modified = runCatching {
                        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                    }.getOrNull()
                    "getcontenttype" -> property.contentType = value.takeIf(String::isNotBlank)
                    "getetag" -> property.etag = value.takeIf(String::isNotBlank)
                    else -> Unit
                }
            }
        }
        stack.removeAt(stack.lastIndex)
        text.setLength(0)
    }

    private fun finishResponse() {
        val item = response ?: throw SAXException("Missing WebDAV response")
        response = null
        val successful = item.properties.filter { it.status in 200..299 }
        val path = item.href?.let(resolvePath)
        val valid = !item.invalid && path != null && (item.status == null || item.status in 200..299) &&
            (item.status != null || successful.isNotEmpty())
        if (!valid || successful.none { it.hasType } ||
                !isWebDavDirectChildOrSelf(requestedPath, path) || entries.containsKey(path)) {
            throw SAXException("Incomplete or ambiguous WebDAV response")
        }
        val entry = NetworkFileEntry(
            path = path,
            isDirectory = successful.any { it.directory },
            sizeBytes = successful.asReversed().firstNotNullOfOrNull { it.size },
            modifiedAtMs = successful.asReversed().firstNotNullOfOrNull { it.modified },
            contentType = successful.asReversed().firstNotNullOfOrNull { it.contentType },
            etag = successful.asReversed().firstNotNullOfOrNull { it.etag },
        )
        entries.putIfAbsent(path, entry)
    }

    private fun status(value: String): Int? = STATUS.find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()
    private class Response(var href: String? = null, var status: Int? = null, var hasStatus: Boolean = false,
        var invalid: Boolean = false, val properties: MutableList<Propstat> = mutableListOf())
    private class Propstat(var status: Int? = null, var hasStatus: Boolean = false, var hasType: Boolean = false, var directory: Boolean = false,
        var size: Long? = null, var modified: Long? = null, var contentType: String? = null, var etag: String? = null)
    private companion object {
        const val MAX_DEPTH = 32
        const val MAX_TEXT = 16 * 1024
        const val MAX_RESPONSES = 100_001
        val STATUS = Regex("\\b(\\d{3})\\b")
    }
}
