package io.github.kurox313.roomtop.data

import kotlinx.serialization.Serializable

/**
 * Everything the user can change. Saved to disk the moment it changes (see [JsonStore]),
 * so nothing is lost if the headset sleeps or the app is killed.
 */
@Serializable
data class Settings(
    val version: Int = 1,
    /** How far the home grid opens in front of you, in meters. */
    val homeDistance: Float = 1.1f,
    /** Accent color for buttons and highlights, as ARGB. */
    val accentArgb: Long = 0xFF7AA7FF,
    /** 0 = clear glass, 1 = solid. */
    val glassOpacity: Float = 0.55f,
    val palmMenuEnabled: Boolean = true,
    /** Which hand opens the palm menu. */
    val palmMenuHand: Hand = Hand.LEFT,
    /** Flip palm detection if the menu opens with the back of the hand on your headset build. */
    val palmMenuFlipped: Boolean = false,
    val keyboardMode: KeyboardMode = KeyboardMode.BUILT_IN,
    val snapToSurfaces: Boolean = true,
    /** Windows you have not looked at for this many seconds stop drawing until you look back. */
    val sleepAfterSeconds: Int = 4,
    /** 0 = no dimming, 1 = room fully dark while cinema mode is on. */
    val cinemaDim: Float = 0.85f,
    /** 72 saves the most battery. 90 and 120 feel smoother. */
    val refreshRate: Int = 72,
    val desktopWebsites: Boolean = false,
    val reopenWindowsOnStart: Boolean = true,
    val favorites: List<Favorite> = defaultFavorites,
    /** Package names pinned to the top of the home grid. */
    val pinnedApps: List<String> = emptyList(),
    /** Package names hidden from the home grid. */
    val hiddenApps: List<String> = emptyList(),
)

@Serializable
enum class Hand { LEFT, RIGHT }

@Serializable
enum class KeyboardMode {
    /** Roomtop's own floating keyboard. Works with hands and controllers. */
    BUILT_IN,
    /** The headset's system keyboard. */
    SYSTEM,
}

@Serializable
data class Favorite(val title: String, val url: String)

val defaultFavorites = listOf(
    Favorite("YouTube", "https://m.youtube.com"),
    Favorite("Wikipedia", "https://en.wikipedia.org"),
    Favorite("Weather", "https://wttr.in"),
    Favorite("SideQuest", "https://sidequestvr.com"),
)
