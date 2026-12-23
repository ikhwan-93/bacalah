package app.bacalah.core

object AppInfo {
    const val NAME = "Bacalah"
    const val VERSION = "0.1.0"

    fun userAgent(platform: String): String = "$NAME/$VERSION ($platform)"
}
