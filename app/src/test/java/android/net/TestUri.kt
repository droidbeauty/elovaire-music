package android.net

import android.os.Parcel

class TestUri(
    private val value: String = "content://test",
) : Uri() {
    override fun buildUpon(): Uri.Builder = Uri.Builder()

    override fun getAuthority(): String = "test"

    override fun getEncodedAuthority(): String = authority

    override fun getEncodedFragment(): String? = null

    override fun getEncodedPath(): String = path

    override fun getEncodedQuery(): String? = null

    override fun getEncodedSchemeSpecificPart(): String = "//test"

    override fun getEncodedUserInfo(): String? = null

    override fun getFragment(): String? = null

    override fun getHost(): String = if (scheme == "elovaire-network") {
        value.substringAfter("://").substringBefore('/').substringBefore('?')
    } else "test"

    override fun getLastPathSegment(): String = "test"

    override fun getPath(): String {
        val authorityAndPath = value.substringAfter("://", value)
        val separator = authorityAndPath.indexOf('/')
        return when {
            separator < 0 -> "/"
            authorityAndPath[separator] == '/' -> authorityAndPath.substring(separator)
            else -> "/${authorityAndPath.substring(separator + 1)}"
        }
    }

    override fun getPathSegments(): List<String> = listOf("test")

    override fun getPort(): Int = -1

    override fun getQuery(): String? = null

    override fun getQueryParameters(key: String): List<String> = value.substringAfter('?', "")
        .split('&')
        .filter { it.substringBefore('=') == key && it.contains('=') }
        .map { java.net.URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8.name()) }

    override fun getQueryParameter(key: String): String? = getQueryParameters(key).firstOrNull()

    override fun getScheme(): String = value.substringBefore("://", "")

    override fun getSchemeSpecificPart(): String = "//test"

    override fun getUserInfo(): String? = null

    override fun isHierarchical(): Boolean = true

    override fun isRelative(): Boolean = false

    override fun toString(): String = value

    override fun equals(other: Any?): Boolean = other is TestUri && other.value == value

    override fun hashCode(): Int = value.hashCode()

    override fun writeToParcel(parcel: Parcel, flags: Int) = Unit

    override fun describeContents(): Int = 0
}
