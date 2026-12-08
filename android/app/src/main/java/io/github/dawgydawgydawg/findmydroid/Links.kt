package io.github.dawgydawgydawg.findmydroid

/** Web pages the app links to. Fill in a store page once the listing is live; null hides its link. */
object Links {
    const val GITHUB = "https://github.com/dawgydawgydawg/findmydroid"
    val FDROID: String? = null // "https://f-droid.org/packages/io.github.dawgydawgydawg.findmydroid/"
    val NEXTCLOUD_STORE: String? = null // "https://apps.nextcloud.com/apps/findmydroid"

    /**
     * This phone's page in the Nextcloud app, from the pairing data:
     * api is ".../apps/findmydroid/device" and the token starts with the device id.
     */
    fun nextcloudPage(api: String?, token: String?): String? {
        if (api.isNullOrBlank() || !api.endsWith("/device")) return null
        val id = token?.substringBefore('.')?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        return api.removeSuffix("device") + (if (id != null) "#device-$id" else "")
    }
}
