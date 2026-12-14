package com.bridge.personal.wear.ui

data class AppMeta(
    val displayName: String,
    val colorHex: Int,
    val shortBadge: String
)

object AppRegistry {
    private val knownApps = mapOf(
        "ph.telegra.Telegraph" to AppMeta("Telegram", 0xFF2AABEE.toInt(), "TG"),
        "net.whatsapp.WhatsApp" to AppMeta("WhatsApp", 0xFF25D366.toInt(), "WA"),
        "com.burbn.instagram" to AppMeta("Instagram", 0xFFE1306C.toInt(), "IG"),
        "com.google.ios.youtube" to AppMeta("YouTube", 0xFFFF0000.toInt(), "YT"),
        "com.apple.MobileSMS" to AppMeta("Messages", 0xFF34C759.toInt(), "MSG"),
        "com.apple.mobilephone" to AppMeta("Phone", 0xFF34C759.toInt(), "CALL"),
        "com.apple.mobilemail" to AppMeta("Mail", 0xFF007AFF.toInt(), "MAIL"),
        "com.spotify.client" to AppMeta("Spotify", 0xFF1DB954.toInt(), "SP"),
        "com.apple.Music" to AppMeta("Apple Music", 0xFFFA243C.toInt(), "AM"),
        "ru.sberbank.sberbankonline" to AppMeta("Сбер", 0xFF21A038.toInt(), "СБ"),
        "com.tinkoff.Tinkoff" to AppMeta("Т-Банк", 0xFFFFDD2D.toInt(), "ТБ")
    )

    fun resolve(bundleId: String): AppMeta {
        knownApps[bundleId]?.let { return it }
        val fallbackName = bundleId.substringAfterLast('.').ifBlank { "iPhone" }
        val badge = fallbackName.take(2).uppercase()
        return AppMeta(fallbackName, 0xFF607D8B.toInt(), badge)
    }
}
