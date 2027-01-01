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
    private val statusLine = STATUS.toPattern().matcher("")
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

    // Nested XML must not replace the text of an identity or status with its suffix.
    private fun insideScalar(): Boolean = when (stack.size) {
        3 -> response != null && (stack.last() == "href" || stack.last() == "status")
        4 -> propstat != null && stack.last() == "status"
        5 -> propstat != null && stack[3] == "prop" && when (stack.last()) {
            "getetag", "getcontentlength", "getlastmodified", "getcontenttype" -> true
            else -> false
        }
        else -> false
    }

    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
        // Preserve unqualified legacy responses, but extensions cannot supply DAV fields.
        val name = if (uri.isNullOrEmpty() || uri == "DAV:") {
            (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfterLast(':')).lowercase(Locale.ROOT)
        } else ""
        if (insideScalar()) throw SAXException("Nested WebDAV response field")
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
            5 -> if (stack[3] == "prop" && name == "resourcetype") propstat?.let {
                if (it.hasType) throw SAXException("Duplicate WebDAV resource type")
                it.hasType = true
            }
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
            3 -> response?.let { finishResponseField(name, it) }
            4 -> if (name == "status") propstat?.let {
                val parsed = status(text.toString().trim())
                if (it.hasStatus || parsed == null) response?.invalid = true
                it.hasStatus = true
                it.status = parsed
            }
            5 -> if (stack[3] == "prop") propstat?.let { finishProperty(name, it) }
        }
        stack.removeAt(stack.lastIndex)
        text.setLength(0)
    }

    private fun finishResponseField(name: String, item: Response) {
        when (name) {
            "href" -> if (item.href != null || text.isBlank()) item.invalid = true else item.href = text.toString().trim()
            "status" -> {
                val parsed = status(text.toString().trim())
                if (item.hasStatus || parsed == null) item.invalid = true
                item.hasStatus = true
                item.status = parsed
            }
            "propstat" -> {
                propstat?.let { fields ->
                    if (!fields.hasStatus) item.invalid = true
                    if (fields.status in 200..299) item.accept(fields)
                }
                propstat = null
            }
            else -> Unit
        }
    }

    private fun finishProperty(name: String, property: Propstat) {
        when (name) {
            "getcontentlength" -> {
                if (property.hasSize) property.invalid = true
                property.hasSize = true
                val value = text.toString().trim()
                property.size = value.byteCount()
                if (value.isNotEmpty() && property.size == null) property.invalid = true
            }
            "getlastmodified" -> {
                if (property.hasModified) property.invalid = true
                property.hasModified = true
                property.modified = try {
                    ZonedDateTime.parse(text.toString().trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                } catch (_: java.time.DateTimeException) {
                    null
                } catch (_: ArithmeticException) {
                    null
                }
            }
            "getcontenttype" -> property.contentType = text.toString().trim().takeIf(String::isNotBlank)
            "getetag" -> {
                if (property.hasEtag) property.invalid = true
                property.hasEtag = true
                property.etag = text.toString().trim().takeIf(String::isNotBlank)
            }
        }
    }

    private fun finishResponse() {
        val item = response ?: throw SAXException("Missing WebDAV response")
        response = null
        val fields = item.fields ?: throw SAXException("Missing successful WebDAV properties")
        val path = item.href?.let(resolvePath)
        val failed = item.invalid || item.status != null && item.status !in 200..299
        if (failed || path == null || !fields.hasType ||
            !isWebDavDirectChildOrSelf(requestedPath, path) || entries.containsKey(path)
        ) throw SAXException("Incomplete or ambiguous WebDAV response")
        entries[path] = NetworkFileEntry(path, fields.directory, fields.size, fields.modified, fields.contentType, fields.etag)
    }

    private fun status(value: String): Int? =
        if (statusLine.reset(value).matches()) statusLine.group(1)?.toIntOrNull() else null

    private class Response {
        var href: String? = null
        var status: Int? = null
        var hasStatus = false
        var invalid = false
        var fields: Propstat? = null
            private set

        fun accept(part: Propstat) {
            if (part.invalid) invalid = true
            val fields = this.fields
            if (fields == null) {
                this.fields = part
                return
            }
            if (part.hasType) {
                if (fields.hasType && fields.directory != part.directory) invalid = true
                fields.hasType = true
                fields.directory = part.directory
            }
            if (part.size != null && fields.size != null && fields.size != part.size) invalid = true
            if (part.etag != null && fields.etag != null && fields.etag != part.etag) invalid = true
            if (part.modified != null && fields.modified != null && fields.modified != part.modified) invalid = true
            fields.size = part.size ?: fields.size
            fields.modified = part.modified ?: fields.modified
            fields.contentType = part.contentType ?: fields.contentType
            fields.etag = part.etag ?: fields.etag
        }
    }

    private class Propstat(var status: Int? = null, var hasStatus: Boolean = false, var hasType: Boolean = false, var directory: Boolean = false,
        var size: Long? = null, var modified: Long? = null, var contentType: String? = null, var etag: String? = null) {
        var invalid = false
        var hasSize = false
        var hasModified = false
        var hasEtag = false
    }

    private companion object {
        const val MAX_DEPTH = 32
        const val MAX_TEXT = 16 * 1024
        const val MAX_RESPONSES = 100_001
        val STATUS = Regex("""HTTP/[0-9]+(?:\.[0-9]+)?[ \t]+([1-5][0-9]{2})(?:[ \t]+.*)?""")
    }
}
