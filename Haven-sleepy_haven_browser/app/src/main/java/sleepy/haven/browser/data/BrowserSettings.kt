package sleepy.haven.browser.data

import android.content.Context

/**
 * How a tab captured by the share target or the mini browser is saved into
 * Zen: a pinned tab (default) or a normal (unpinned) tab.
 */
enum class SaveKind(val storageValue: String) {
    PINNED("pinned"),
    NORMAL("normal"),
    ;

    companion object {
        fun fromStorage(value: String?): SaveKind =
            entries.firstOrNull { it.storageValue == value } ?: PINNED
    }
}

/**
 * Where the spaces screen's action bar (history, search, settings) sits:
 * above the essentials grid or below the space switcher (default).
 */
enum class ToolbarPlacement(val storageValue: String) {
    TOP("top"),
    BOTTOM("bottom"),
    ;

    companion object {
        fun fromStorage(value: String?): ToolbarPlacement =
            entries.firstOrNull { it.storageValue == value } ?: BOTTOM
    }
}

/** The kinds of synced data the account menu lets the reader switch on or off. */
enum class SyncKind(val storageKey: String) {
    /** Spaces, desktop tabs and essentials. */
    SPACES("sync_spaces"),
    PASSWORDS("sync_passwords"),
    /** Browsing history from the account's other devices. */
    ACTIVITY("sync_activity"),
    /** Open tabs on the account's other computers. */
    TABS("sync_tabs"),
}

/** Whether the app is light, dark, or does what the phone does. */
enum class ThemeMode(val storageValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    /** Whether the app is dark, given whether the phone is. */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromStorage(value: String?): ThemeMode? = entries.firstOrNull { it.storageValue == value }
    }
}

/**
 * How many essentials sit on one row of the start-page grid.
 *
 * A local layout preference stored under [BrowserSettings.KEY_ESSENTIALS_COLUMNS]
 * and edited in the settings sheet (Advanced).
 */
enum class EssentialsColumns(val storageValue: String) {
    /** Adaptive default: 1–4 items fill one row, 5–6 use three columns, 7+ use four. */
    AUTOMATIC("automatic"),
    ONE("1"),
    TWO("2"),
    THREE("3"),
    FOUR("4"),
    FIVE("5"),
    ;

    /**
     * Columns for a grid holding [count] essentials. A fixed choice is capped
     * at the item count so a short final row never leaves an empty column
     * behind — it stretches to fill the width instead. Never below one.
     */
    fun columnCountFor(count: Int): Int = when (this) {
        AUTOMATIC -> when {
            count <= 0 -> 1
            count <= 4 -> count
            count <= 6 -> 3
            else -> 4
        }
        ONE -> 1
        TWO -> count.coerceIn(1, 2)
        THREE -> count.coerceIn(1, 3)
        FOUR -> count.coerceIn(1, 4)
        FIVE -> count.coerceIn(1, 5)
    }

    companion object {
        fun fromStorage(value: String?): EssentialsColumns =
            entries.firstOrNull { it.storageValue == value } ?: AUTOMATIC
    }
}

/**
 * Whether tapping a tab opens the URL in the system default browser
 * instead of the in-app mini-browser, plus the essentials grid columns and
 * the pinned/normal save kind.
 */
object BrowserSettings {
    const val PREFS_NAME = "zen_prefs"
    const val KEY_ALWAYS_OPEN_EXTERNALLY = "always_open_links_externally"
    const val KEY_ESSENTIALS_COLUMNS = "essentials_columns"
    const val KEY_SAVE_KIND = "save_tab_kind"
    const val KEY_TOOLBAR_PLACEMENT = "toolbar_placement"
    const val KEY_OPEN_INTO_SEARCH = "open_into_search"
    const val KEY_DARK_MODE = "dark_mode"
    const val KEY_THEME_MODE = "theme_mode"
    const val KEY_OLED_MODE = "oled_mode"
    const val KEY_KEEP_ONLY_CHOSEN_PAGES = "keep_only_chosen_pages"
    const val KEY_KEPT_PAGE_LIFETIME = "kept_page_lifetime"
    const val KEY_SUGGEST_MOST_VISITED = "suggest_most_visited"
    const val KEY_LAST_SYNCED_AT = "last_synced_at"

    fun get(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ALWAYS_OPEN_EXTERNALLY, false)

    fun set(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALWAYS_OPEN_EXTERNALLY, enabled)
            .apply()
    }

    /** How many essentials share a grid row; adaptive when never chosen. */
    fun getEssentialsColumns(context: Context): EssentialsColumns =
        EssentialsColumns.fromStorage(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ESSENTIALS_COLUMNS, null),
        )

    fun setEssentialsColumns(context: Context, columns: EssentialsColumns) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ESSENTIALS_COLUMNS, columns.storageValue)
            .apply()
    }

    /** How shared/mini-browser tabs are saved; pinned when never chosen. */
    fun getSaveKind(context: Context): SaveKind =
        SaveKind.fromStorage(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SAVE_KIND, null),
        )

    fun setSaveKind(context: Context, kind: SaveKind) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVE_KIND, kind.storageValue)
            .apply()
    }

    /** Where the action bar sits; bottom when the user never chose. */
    fun getToolbarPlacement(context: Context): ToolbarPlacement =
        ToolbarPlacement.fromStorage(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_TOOLBAR_PLACEMENT, null),
        )

    fun setToolbarPlacement(context: Context, placement: ToolbarPlacement) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TOOLBAR_PLACEMENT, placement.storageValue)
            .apply()
    }

    /** Whether each download asks for its folder; off saves straight to Downloads. */
    fun getAskDownloadLocation(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("askDownloadLocation", true)

    fun setAskDownloadLocation(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("askDownloadLocation", enabled)
            .apply()
    }

    /** Whether the app opens into a new search tab; off when never chosen. */
    fun getOpenIntoSearch(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_OPEN_INTO_SEARCH, true)

    fun setOpenIntoSearch(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OPEN_INTO_SEARCH, enabled)
            .apply()
    }

    /**
     * The chosen theme. Before there was a choice, "dark mode" and "OLED black"
     * were two switches that each forced dark: either one on means dark.
     */
    fun getThemeMode(context: Context): ThemeMode {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ThemeMode.fromStorage(prefs.getString(KEY_THEME_MODE, null))?.let { return it }
        return if (prefs.getBoolean(KEY_DARK_MODE, false) || prefs.getBoolean(KEY_OLED_MODE, false)) {
            ThemeMode.DARK
        } else {
            ThemeMode.SYSTEM
        }
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.storageValue)
            .apply()
    }

    fun getOledMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_OLED_MODE, false)

    fun setOledMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OLED_MODE, enabled)
            .apply()
    }

    /** Whether only the pages the user keeps stay open; off when never chosen. */
    fun getKeepOnlyChosenPages(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_KEEP_ONLY_CHOSEN_PAGES, false)

    fun setKeepOnlyChosenPages(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_KEEP_ONLY_CHOSEN_PAGES, enabled)
            .apply()
    }

    /** Whether a tab that was not kept is archived instead of deleted; on when never chosen. */
    fun getArchiveUnkept(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("archive_unkept", true)

    fun setArchiveUnkept(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("archive_unkept", enabled)
            .apply()
    }

    /** How long an unused page stays; a month when never chosen. */
    fun getKeptPageLifetime(context: Context): KeptPageLifetime =
        KeptPageLifetime.fromStorage(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_KEPT_PAGE_LIFETIME, null),
        )

    fun setKeptPageLifetime(context: Context, lifetime: KeptPageLifetime) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_KEPT_PAGE_LIFETIME, lifetime.storageValue)
            .apply()
    }

    /** Whether search suggestions show most visited sites; on when never chosen. */
    fun getSuggestMostVisited(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SUGGEST_MOST_VISITED, true)

    fun setSuggestMostVisited(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SUGGEST_MOST_VISITED, enabled)
            .apply()
    }

    /** Whether [kind] syncs with the account; everything does until switched off. */
    fun getSyncChoice(context: Context, kind: SyncKind): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(kind.storageKey, true)

    fun setSyncChoice(context: Context, kind: SyncKind, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(kind.storageKey, enabled)
            .apply()
    }

    /** When the account last synced (epoch ms), or null when it never has. */
    fun getLastSyncedAt(context: Context): Long? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .takeIf { it.contains(KEY_LAST_SYNCED_AT) }
            ?.getLong(KEY_LAST_SYNCED_AT, 0L)

    fun setLastSyncedAt(context: Context, millis: Long?) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        if (millis == null) editor.remove(KEY_LAST_SYNCED_AT) else editor.putLong(KEY_LAST_SYNCED_AT, millis)
        editor.apply()
    }
}
