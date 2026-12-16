package com.bridge.personal.wear.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.vector.ImageVector

data class AppMeta(
    val displayName: String,
    val colorHex: Int,
    val shortBadge: String,
    val icon: ImageVector
)

object AppRegistry {
    private val knownApps = mapOf(
        // Messengers & Social
        "ph.telegra.Telegraph" to AppMeta("Telegram", 0xFF2AABEE.toInt(), "TG", Icons.Rounded.Send),
        "net.whatsapp.WhatsApp" to AppMeta("WhatsApp", 0xFF25D366.toInt(), "WA", Icons.Rounded.Chat),
        "com.burbn.instagram" to AppMeta("Instagram", 0xFFE1306C.toInt(), "IG", Icons.Rounded.PhotoCamera),
        "com.vk.vkclient" to AppMeta("VK", 0xFF0077FF.toInt(), "VK", Icons.Rounded.Chat),
        "com.hammerandchisel.discord" to AppMeta("Discord", 0xFF5865F2.toInt(), "DC", Icons.Rounded.Chat),
        "com.atebits.Tweetie2" to AppMeta("X", 0xFF1C1C1E.toInt(), "X", Icons.Rounded.Chat),
        "com.reddit.Reddit" to AppMeta("Reddit", 0xFFFF4500.toInt(), "RD", Icons.Rounded.Chat),
        "com.zhiliaoapp.musically" to AppMeta("TikTok", 0xFF1C1C1E.toInt(), "TT", Icons.Rounded.PlayArrow),

        // Apple & System
        "com.apple.MobileSMS" to AppMeta("Messages", 0xFF34C759.toInt(), "MSG", Icons.Rounded.Sms),
        "com.apple.mobilephone" to AppMeta("Phone", 0xFF34C759.toInt(), "CALL", Icons.Rounded.Phone),
        "com.apple.facetime" to AppMeta("FaceTime", 0xFF34C759.toInt(), "FT", Icons.Rounded.Phone),
        "com.apple.mobilemail" to AppMeta("Mail", 0xFF007AFF.toInt(), "MAIL", Icons.Rounded.Email),
        "com.google.Gmail" to AppMeta("Gmail", 0xFFEA4335.toInt(), "GM", Icons.Rounded.Email),
        "com.apple.mobilecal" to AppMeta("Calendar", 0xFFFF3B30.toInt(), "CAL", Icons.Rounded.CalendarMonth),
        "com.apple.reminders" to AppMeta("Reminders", 0xFFFF9500.toInt(), "REM", Icons.Rounded.CalendarMonth),
        "com.apple.mobilenotes" to AppMeta("Notes", 0xFFFFCC00.toInt(), "NOTE", Icons.Rounded.Work),

        // Media & Browsers
        "com.google.ios.youtube" to AppMeta("YouTube", 0xFFFF0000.toInt(), "YT", Icons.Rounded.PlayArrow),
        "com.spotify.client" to AppMeta("Spotify", 0xFF1DB954.toInt(), "SP", Icons.Rounded.MusicNote),
        "com.apple.Music" to AppMeta("Apple Music", 0xFFFA243C.toInt(), "AM", Icons.Rounded.MusicNote),
        "ru.yandex.music" to AppMeta("Яндекс Музыка", 0xFFFFCC00.toInt(), "ЯМ", Icons.Rounded.MusicNote),
        "com.google.chrome.ios" to AppMeta("Chrome", 0xFF4285F4.toInt(), "CR", Icons.Rounded.Public),
        "com.apple.mobilesafari" to AppMeta("Safari", 0xFF0A84FF.toInt(), "SF", Icons.Rounded.Public),

        // Banks
        "ru.sberbank.sberbankonline" to AppMeta("Сбер", 0xFF21A038.toInt(), "СБ", Icons.Rounded.AccountBalance),
        "com.tinkoff.Tinkoff" to AppMeta("Т-Банк", 0xFFFFDD2D.toInt(), "ТБ", Icons.Rounded.AccountBalance),
        "ru.alfabank.oavdo.amobile" to AppMeta("Альфа-Банк", 0xFFEF3124.toInt(), "АБ", Icons.Rounded.AccountBalance),
        "ru.vtb.vtb24" to AppMeta("ВТБ", 0xFF0A2896.toInt(), "ВТБ", Icons.Rounded.AccountBalance),

        // Shopping, Maps & Work
        "ru.ozon.app" to AppMeta("Ozon", 0xFF005BFF.toInt(), "OZ", Icons.Rounded.ShoppingBag),
        "ru.wildberries.wb" to AppMeta("Wildberries", 0xFFCB11AB.toInt(), "WB", Icons.Rounded.ShoppingBag),
        "ru.avito.app" to AppMeta("Авито", 0xFF00AAFF.toInt(), "AV", Icons.Rounded.ShoppingBag),
        "ru.yandex.taxi" to AppMeta("Яндекс Go", 0xFFFFCC00.toInt(), "GO", Icons.Rounded.DirectionsCar),
        "ru.yandex.yandexmaps" to AppMeta("Яндекс Карты", 0xFFFF3333.toInt(), "ЯК", Icons.Rounded.Map),
        "ru.2gis.2gis" to AppMeta("2ГИС", 0xFF1FA438.toInt(), "2G", Icons.Rounded.Map),
        "com.github.Storm" to AppMeta("GitHub", 0xFF24292E.toInt(), "GH", Icons.Rounded.Code),
        "com.tinyspeck.chatlyio" to AppMeta("Slack", 0xFF4A154B.toInt(), "SL", Icons.Rounded.Work),
        "notion.id" to AppMeta("Notion", 0xFF2C2C2E.toInt(), "NT", Icons.Rounded.Work)
    )

    fun resolve(bundleId: String): AppMeta {
        knownApps[bundleId]?.let { return it }
        val fallbackName = bundleId.substringAfterLast('.').ifBlank { "iPhone" }
        val badge = fallbackName.take(2).uppercase()
        return AppMeta(fallbackName, 0xFF546E7A.toInt(), badge, Icons.Rounded.Notifications)
    }
}
