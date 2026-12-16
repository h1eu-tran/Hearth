package dev.hearth.ui.icons

import dev.hearth.ui.R

/**
 * The real logos of programs and services outside Hearth. An icon named "logo:spotify" draws one in its own colours, so it
 * works wherever an icon name does. They belong to their owners and come from dashboard-icons, devicon and Wikimedia Commons.
 */
object Logos {
    private const val PREFIX = "logo:"

    private val all = mapOf(
        "adguard" to R.drawable.logo_adguard_home, "after effects" to R.drawable.logo_aftereffects, "bitwarden" to R.drawable.logo_bitwarden,
        "blender" to R.drawable.logo_blender, "blynk" to R.drawable.logo_blynk, "brave" to R.drawable.logo_brave, "chatgpt" to R.drawable.logo_chatgpt,
        "claude" to R.drawable.logo_claude, "discord" to R.drawable.logo_discord, "docker" to R.drawable.logo_docker, "dropbox" to R.drawable.logo_dropbox,
        "epic games" to R.drawable.logo_epic_games, "facebook" to R.drawable.logo_facebook, "messenger" to R.drawable.logo_facebook_messenger,
        "facebook messenger" to R.drawable.logo_facebook_messenger, "figma" to R.drawable.logo_figma, "firefox" to R.drawable.logo_firefox,
        "mozilla firefox" to R.drawable.logo_firefox, "frigate" to R.drawable.logo_frigate, "github" to R.drawable.logo_github, "gitlab" to R.drawable.logo_gitlab,
        "gmail" to R.drawable.logo_gmail, "google calendar" to R.drawable.logo_google_calendar, "google chrome" to R.drawable.logo_google_chrome,
        "chrome" to R.drawable.logo_google_chrome, "google docs" to R.drawable.logo_google_docs, "google drive" to R.drawable.logo_google_drive,
        "google maps" to R.drawable.logo_google_maps, "google meet" to R.drawable.logo_google_meet, "google photos" to R.drawable.logo_google_photos,
        "google sheets" to R.drawable.logo_google_sheets, "home assistant" to R.drawable.logo_home_assistant, "illustrator" to R.drawable.logo_illustrator,
        "instagram" to R.drawable.logo_instagram, "jellyfin" to R.drawable.logo_jellyfin, "league of legends" to R.drawable.logo_league_of_legends,
        "lightroom" to R.drawable.logo_lightroom, "linear" to R.drawable.logo_linear, "edge" to R.drawable.logo_microsoft_edge,
        "excel" to R.drawable.logo_microsoft_excel, "onedrive" to R.drawable.logo_microsoft_onedrive, "onenote" to R.drawable.logo_microsoft_onenote,
        "outlook" to R.drawable.logo_microsoft_outlook, "powerpoint" to R.drawable.logo_microsoft_powerpoint, "teams" to R.drawable.logo_microsoft_teams,
        "word" to R.drawable.logo_microsoft_word, "n8n" to R.drawable.logo_n8n, "netflix" to R.drawable.logo_netflix, "notion" to R.drawable.logo_notion,
        "obs" to R.drawable.logo_obs, "obsidian" to R.drawable.logo_obsidian, "1password" to R.drawable.logo_onepassword, "opera" to R.drawable.logo_opera,
        "photoshop" to R.drawable.logo_photoshop, "plex" to R.drawable.logo_plex, "portainer" to R.drawable.logo_portainer, "postman" to R.drawable.logo_postman,
        "premiere" to R.drawable.logo_premiere, "proton mail" to R.drawable.logo_proton_mail, "riot" to R.drawable.logo_riot_games,
        "sharex" to R.drawable.logo_sharex, "slack" to R.drawable.logo_slack, "spotify" to R.drawable.logo_spotify, "steam" to R.drawable.logo_steam,
        "syncthing" to R.drawable.logo_syncthing, "tailscale" to R.drawable.logo_tailscale, "telegram" to R.drawable.logo_telegram,
        "terminal" to R.drawable.logo_terminal, "windows terminal" to R.drawable.logo_terminal, "tiktok" to R.drawable.logo_tiktok,
        "todoist" to R.drawable.logo_todoist, "twitch" to R.drawable.logo_twitch, "unity" to R.drawable.logo_unity, "unreal engine" to R.drawable.logo_unreal_engine,
        "vivaldi" to R.drawable.logo_vivaldi, "vlc" to R.drawable.logo_vlc, "vs code" to R.drawable.logo_vscode, "vscode" to R.drawable.logo_vscode,
        "visual studio code" to R.drawable.logo_vscode, "whatsapp" to R.drawable.logo_whatsapp, "youtube" to R.drawable.logo_youtube,
        "youtube music" to R.drawable.logo_youtube_music, "zalo" to R.drawable.logo_zalo, "zoom" to R.drawable.logo_zoom,
    )

    /** Everyday words as well, so only the whole name counts: "Word" is the program, "Word list" is not. */
    private val wholeName = setOf("word", "edge", "teams", "linear", "unity", "terminal", "obs", "riot", "opera", "steam", "zoom", "messenger", "outlook", "claude", "brave")
    private val longestFirst = all.keys.sortedByDescending { it.length }
    /** What makers and installers put around a name: "Adobe Photoshop 2026", "OBS Studio (64bit)". */
    private val maker = Regex("^(adobe|microsoft) ")
    private val rest = Regex("""( (pro|cc|classic|studio|games|client|desktop|browser|media player|home|\d{2,4}|\(.*\)))+$""")

    private fun key(name: String): String? {
        val whole = name.trim().lowercase()
        val n = whole.replace(maker, "").replace(rest, "")
        listOf(whole, n).firstOrNull { it in all }?.let { return it }
        return longestFirst.firstOrNull { k -> k !in wholeName && n.startsWith("$k ") }
    }

    /** The icon name of [name]'s logo, or [icon] when there is none. */
    fun or(name: String, icon: String): String = key(name)?.let { PREFIX + it } ?: icon

    fun isLogo(icon: String) = icon.startsWith(PREFIX)
    internal fun drawable(icon: String): Int? = if (isLogo(icon)) all[icon.removePrefix(PREFIX)] else null
}
