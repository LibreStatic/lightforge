package android.net

/** The unit-test android.jar stubs every Uri factory, and the fake engine never reads the value. */
fun fakeUri(): Uri = object : Uri() {
    override fun isHierarchical() = true
    override fun isRelative() = false
    override fun getScheme(): String? = null
    override fun getSchemeSpecificPart(): String? = null
    override fun getEncodedSchemeSpecificPart(): String? = null
    override fun getAuthority(): String? = null
    override fun getEncodedAuthority(): String? = null
    override fun getUserInfo(): String? = null
    override fun getEncodedUserInfo(): String? = null
    override fun getHost(): String? = null
    override fun getPort() = -1
    override fun getPath(): String? = null
    override fun getEncodedPath(): String? = null
    override fun getQuery(): String? = null
    override fun getEncodedQuery(): String? = null
    override fun getFragment(): String? = null
    override fun getEncodedFragment(): String? = null
    override fun getPathSegments(): List<String> = emptyList()
    override fun getLastPathSegment(): String? = null
    override fun buildUpon(): Builder = throw UnsupportedOperationException()
    override fun writeToParcel(dest: android.os.Parcel, flags: Int) = Unit
    override fun describeContents() = 0
    override fun equals(other: Any?) = this === other
    override fun hashCode() = 0
    override fun compareTo(other: Uri?) = 0
    override fun toString() = "fake://uri"
}
