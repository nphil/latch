package net.nateshome.rootmanager.core

/** Brand values, generated into BuildConfig from `brand/brand.properties`. Nothing else holds the name. */
object Brand {
    val name: String get() = BuildConfig.BRAND_NAME
    val slug: String get() = BuildConfig.BRAND_SLUG
    val tagline: String get() = BuildConfig.BRAND_TAGLINE

    /** GitHub `owner/name`. */
    val repo: String get() = BuildConfig.BRAND_REPO
    val repoUrl: String get() = "https://github.com/$repo"

    /** Seed colour as 0xAARRGGBB (alpha forced to FF). */
    val seedColor: Int get() = parseColor(BuildConfig.BRAND_SEED_COLOR)

    internal fun parseColor(hex: String): Int {
        val digits = hex.trim().removePrefix("#")
        require(digits.length == 6 && digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            "seed colour must be #RRGGBB: $hex"
        }
        return (0xFF000000L or digits.toLong(16)).toInt()
    }
}
