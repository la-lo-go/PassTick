package org.ligi.passandroid.repository

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.ligi.passandroid.model.comparator.PassSortOrder
import org.json.JSONArray
import org.json.JSONObject
import org.ligi.passandroid.reminder.NotificationPolicySettings
import org.ligi.passandroid.reminder.NotificationLockScreenDetail
import org.ligi.passandroid.reminder.NotificationAction

enum class ThemeMode { SYSTEM, LIGHT, DARK }

// Light primaries of the removed curated palettes. They keep the visual identity of a user who
// picked a palette before the seed model existed.
internal val legacyAccentSeeds = mapOf(
    "BLUE" to 0xFF2859C5L,
    "INDIGO" to 0xFF565FA8L,
    "PURPLE" to 0xFF6750A4L,
    "PINK" to 0xFF8E4957L,
    "RED" to 0xFFBA1A1AL,
    "ORANGE" to 0xFF964F00L,
    "AMBER" to 0xFF745B00L,
    "YELLOW" to 0xFF6E5D00L,
    "GREEN" to 0xFF006C4CL,
    "TEAL" to 0xFF00796BL,
    "CYAN" to 0xFF00696EL,
    "BROWN" to 0xFF765848L,
)

internal data class AccentSettings(val dynamicColors: Boolean, val accentColor: Long?)

internal fun resolveAccentSettings(
    storedDynamicColors: Boolean?,
    storedAccentColor: Long?,
    legacyPalette: String?,
): AccentSettings {
    if (storedDynamicColors != null || storedAccentColor != null) {
        return AccentSettings(storedDynamicColors ?: true, storedAccentColor)
    }
    val seed = legacyPalette
        ?.takeUnless { it == "DYNAMIC" }
        ?.let(legacyAccentSeeds::get)
        ?: return AccentSettings(true, null)
    return AccentSettings(false, seed)
}

enum class PassCategoryRole { INBOX, FAVORITES, ARCHIVE, PAST, TRASH, CUSTOM }

// The declaration order is the default order of the pass screen.
enum class PassDetailSection {
    ARTWORK,
    FIELDS,
    BARCODE,
    ACTIONS,
    BACK_FIELDS,
    LOCATIONS,
    NOTES,
}

// These sections were added after the first release. A stored order without them gets them right after the ticket.
private val SectionsAddedAfterRelease = setOf(PassDetailSection.ACTIONS, PassDetailSection.BACK_FIELDS)

// The old default put the code before the details. The order now decides which part of the ticket is on top, so
// this unchanged default moves to the new one and keeps the code at the bottom.
private val OrderBeforeTicketOrdering = listOf(
    PassDetailSection.ARTWORK,
    PassDetailSection.BARCODE,
    PassDetailSection.FIELDS,
    PassDetailSection.LOCATIONS,
    PassDetailSection.NOTES,
)

enum class HomeCardSection {
    ARTWORK,
    TITLE,
    PRIMARY_FIELD,
    DATE,
    CREATOR,
    PASS_TYPE,
    CATEGORY,
}

val defaultHomeCardSectionOrder = HomeCardSection.entries
val defaultHiddenHomeCardSections = setOf(HomeCardSection.CREATOR, HomeCardSection.PASS_TYPE)

fun normalizeHomeCardSectionOrder(sections: List<HomeCardSection>): List<HomeCardSection> =
    listOf(HomeCardSection.ARTWORK) +
        (sections + defaultHomeCardSectionOrder).distinct().filterNot { it == HomeCardSection.ARTWORK }

/** True when the pass view shows the code before the details, so the ticket is upside down. */
fun ticketCodeOnTop(order: List<PassDetailSection>, hidden: Set<PassDetailSection>): Boolean {
    val visible = order.filterNot(hidden::contains)
    return PassDetailSection.BARCODE in visible && PassDetailSection.FIELDS in visible &&
        visible.indexOf(PassDetailSection.BARCODE) < visible.indexOf(PassDetailSection.FIELDS)
}

val defaultPassDetailSectionOrder = PassDetailSection.entries

fun normalizePassDetailSectionOrder(sections: List<PassDetailSection>): List<PassDetailSection> {
    val known = sections.distinct()
    if (known.filterNot { it in SectionsAddedAfterRelease } == OrderBeforeTicketOrdering) return defaultPassDetailSectionOrder
    val added = defaultPassDetailSectionOrder.filter { it in SectionsAddedAfterRelease && it !in known }
    val afterTicket = known.indexOfLast { it == PassDetailSection.BARCODE || it == PassDetailSection.FIELDS } + 1
    // Without a ticket section in the saved list, the default order decides where the new sections go.
    val withAdded = if (afterTicket == 0) known else known.take(afterTicket) + added + known.drop(afterTicket)
    return (withAdded + defaultPassDetailSectionOrder).distinct()
}

private fun <T> List<T>.move(item: T, offset: Int): List<T> {
    val from = indexOf(item)
    if (from < 0 || size < 2) return this
    val to = (from + offset).coerceIn(indices)
    if (from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

private fun <T> Set<T>.withVisibility(item: T, visible: Boolean): Set<T> =
    toMutableSet().apply { if (visible) remove(item) else add(item) }

data class PassCategory(
    val id: String,
    val name: String,
    val colorArgb: Long,
    val role: PassCategoryRole = PassCategoryRole.CUSTOM,
    val icon: String = "label",
)

fun PassCategory.isUserOrganized(): Boolean = when (role) {
    PassCategoryRole.INBOX,
    PassCategoryRole.TRASH,
    -> false
    PassCategoryRole.FAVORITES,
    PassCategoryRole.ARCHIVE,
    PassCategoryRole.PAST,
    PassCategoryRole.CUSTOM,
    -> true
}

private val builtInPassCategories = listOf(
    PassCategory("new", "Inbox", 0xFF3F51B5, PassCategoryRole.INBOX),
    PassCategory("favorites", "Pinned", 0xFFC2185B, PassCategoryRole.FAVORITES),
    PassCategory("archive", "Archive", 0xFF546E7A, PassCategoryRole.ARCHIVE),
    PassCategory("past", "Past", 0xFF6D4C41, PassCategoryRole.PAST),
    PassCategory("trash", "Trash", 0xFFC62828, PassCategoryRole.TRASH),
)

val recommendedPassTags = listOf(
    PassCategory("travel", "Travel", 0xFF1565C0, icon = "flight"),
    PassCategory("events", "Events", 0xFF7B1FA2, icon = "event"),
    PassCategory("loyalty", "Loyalty", 0xFFF57C00, icon = "star"),
    PassCategory("work", "Work", 0xFF00796B, icon = "work"),
    PassCategory("food", "Food and drink", 0xFFD84315, icon = "food"),
    PassCategory("shopping", "Shopping", 0xFFAD1457, icon = "shopping"),
    PassCategory("sports", "Sports", 0xFF2E7D32, icon = "sports"),
    PassCategory("entertainment", "Entertainment", 0xFF6A1B9A, icon = "movie"),
    PassCategory("music", "Music", 0xFF4527A0, icon = "music"),
    PassCategory("health", "Health", 0xFF00838F, icon = "health"),
    PassCategory("education", "Education", 0xFF283593, icon = "school"),
    PassCategory("transport", "Transport", 0xFF37474F, icon = "train"),
)

val defaultPassCategories = builtInPassCategories + recommendedPassTags

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledBlackBackground: Boolean = false,
    val dynamicColors: Boolean = true,
    /** Only applies while [dynamicColors] is on: each pass screen then uses a scheme from the pass color. */
    val passDynamicColors: Boolean = true,
    val accentColor: Long? = null,
    val colorStyle: ColorStyle = ColorStyle.TONAL_SPOT,
    val automaticBrightness: Boolean = true,
    val codeSizeStep: Int = 1,
    val codeWhiteSurround: Boolean = false,
    val codeExtraQuietZone: Boolean = false,
    val codeRotateQuarterTurn: Boolean = false,
    val codeKeepScreenOn: Boolean = true,
    val sortOrder: PassSortOrder = PassSortOrder.DATE_DESC,
    val passOrder: List<String> = emptyList(),
    /** Home filter selected by the user. Survives process death; validated against the live categories. */
    val selectedCategoryId: String? = null,
    val categories: List<PassCategory> = defaultPassCategories,
    val highlightTodayPasses: Boolean = true,
    val automaticallyMarkPast: Boolean = false,
    val offerCalendarAfterImport: Boolean = false,
    val remindersEnabled: Boolean = false,
    val reminderMinutes: Set<Int> = setOf(60),
    val reminderExcludedPassIds: Set<String> = emptySet(),
    val reminderLeadMinutesByPass: Map<String, Int> = emptyMap(),
    val reminderExactPassIds: Set<String> = emptySet(),
    val pinnedTagIds: Set<String> = emptySet(),
    val reminderActionsByPass: Map<String, Set<NotificationAction>> = emptyMap(),
    val notificationAccessWindowMinutes: Int = 15,
    val notificationExactTiming: Boolean = false,
    val notificationActionsEnabled: Boolean = true,
    val notificationLockScreenDetail: NotificationLockScreenDetail = NotificationLockScreenDetail.HIDE_SENSITIVE,
    val passDetailSectionOrder: List<PassDetailSection> = defaultPassDetailSectionOrder,
    val hiddenPassDetailSections: Set<PassDetailSection> = emptySet(),
    val homeCardSectionOrder: List<HomeCardSection> = defaultHomeCardSectionOrder,
    val hiddenHomeCardSections: Set<HomeCardSection> = defaultHiddenHomeCardSections,
    val lockAllPasses: Boolean = false,
    val showProtectedPassLockIcon: Boolean = true,
    val blurProtectedPassCards: Boolean = false,
    val separateProtectedPasses: Boolean = false,
    val blockScreenshots: Boolean = false,
    val trashEnabled: Boolean = true,
    val imageExport: PassExportSettings = PassExportSettings(),
    /** The pass pinned to the code widget and the Quick Settings tile. Null means automatic. */
    val codePassId: String? = null,
    /** Marks the codes on the document of a pass. */
    val showCodeHighlights: Boolean = true,
) {
    val notificationPolicySettings: NotificationPolicySettings get() = NotificationPolicySettings(
        accessWindowMinutes = notificationAccessWindowMinutes,
        exactTiming = notificationExactTiming,
        actionsEnabled = notificationActionsEnabled,
        lockScreenDetail = notificationLockScreenDetail,
        lockAllPasses = lockAllPasses,
    )
}

interface SettingsRepository {
    val settings: Flow<AppSettings>

        suspend fun setThemeMode(value: ThemeMode)
    suspend fun setAmoledBlackBackground(value: Boolean)
    suspend fun setDynamicColors(value: Boolean)
    suspend fun setPassDynamicColors(value: Boolean)
    suspend fun setAccentColor(value: Long?)
    suspend fun setColorStyle(value: ColorStyle)
    suspend fun setAutomaticBrightness(value: Boolean)
    suspend fun setCodeSizeStep(value: Int)
    suspend fun setCodeWhiteSurround(value: Boolean)
    suspend fun setCodeExtraQuietZone(value: Boolean)
    suspend fun setCodeRotateQuarterTurn(value: Boolean)
    suspend fun setCodeKeepScreenOn(value: Boolean)
    suspend fun setSortOrder(value: PassSortOrder)
    suspend fun setPassOrder(value: List<String>)
    suspend fun setSelectedCategoryId(value: String?)
    suspend fun setCategories(value: List<PassCategory>)
    suspend fun setHighlightTodayPasses(value: Boolean)
    suspend fun setAutomaticallyMarkPast(value: Boolean)
    suspend fun setOfferCalendarAfterImport(value: Boolean)
    suspend fun setRemindersEnabled(value: Boolean)
    suspend fun setReminderMinutes(value: Set<Int>)
    suspend fun setReminderExcludedPassIds(value: Set<String>)
    suspend fun setReminderLeadMinutesByPass(value: Map<String, Int>)
    suspend fun setReminderExactPassIds(value: Set<String>)
    suspend fun setPinnedTagIds(value: Set<String>)
    suspend fun setReminderActionsByPass(value: Map<String, Set<NotificationAction>>)
    suspend fun setNotificationAccessWindowMinutes(value: Int)
    suspend fun setNotificationExactTiming(value: Boolean)
    suspend fun setNotificationActionsEnabled(value: Boolean)
    suspend fun setNotificationLockScreenDetail(value: NotificationLockScreenDetail)
    suspend fun setPassDetailLayout(order: List<PassDetailSection>, hidden: Set<PassDetailSection>)
    suspend fun setHomeCardLayout(order: List<HomeCardSection>, hidden: Set<HomeCardSection>)
    suspend fun movePassDetailSection(section: PassDetailSection, offset: Int)
    suspend fun setPassDetailSectionVisible(section: PassDetailSection, visible: Boolean)
    suspend fun moveHomeCardSection(section: HomeCardSection, offset: Int)
    suspend fun setHomeCardSectionVisible(section: HomeCardSection, visible: Boolean)
    suspend fun setLockAllPasses(value: Boolean)
    suspend fun setShowProtectedPassLockIcon(value: Boolean)
    suspend fun setBlurProtectedPassCards(value: Boolean)
    suspend fun setSeparateProtectedPasses(value: Boolean)
    suspend fun setBlockScreenshots(value: Boolean)
    suspend fun setTrashEnabled(value: Boolean)
    suspend fun setImageExportTemplate(value: PassExportTemplate)
    suspend fun setImageExportOptions(template: PassExportTemplate, value: PassImageExportOptions)
    suspend fun setCodePassId(value: String?)
    suspend fun setShowCodeHighlights(value: Boolean)
}

private val Context.settingsDataStore by preferencesDataStore(name = "app_settings")

class DataStoreSettingsRepository(private val context: Context) : SettingsRepository {
    override val settings = context.settingsDataStore.data.map { preferences ->
        val accent = resolveAccentSettings(
            storedDynamicColors = preferences[DYNAMIC_COLORS],
            storedAccentColor = preferences[ACCENT_COLOR],
            legacyPalette = preferences[ACCENT],
        )
        AppSettings(
            themeMode = preferences[THEME]?.let { value ->
                if (value == "AMOLED") ThemeMode.DARK else runCatching { ThemeMode.valueOf(value) }.getOrNull()
            } ?: ThemeMode.SYSTEM,
            amoledBlackBackground = preferences[AMOLED_BLACK_BACKGROUND] ?: (preferences[THEME] == "AMOLED"),
            dynamicColors = accent.dynamicColors,
            passDynamicColors = preferences[PASS_DYNAMIC_COLORS] ?: true,
            accentColor = accent.accentColor,
            colorStyle = preferences[COLOR_STYLE]?.let { value ->
                runCatching { ColorStyle.valueOf(value) }.getOrNull()
            } ?: ColorStyle.TONAL_SPOT,
            automaticBrightness = preferences[AUTOMATIC_BRIGHTNESS] ?: true,
            codeSizeStep = (preferences[CODE_SIZE_STEP] ?: 1).coerceIn(0, 2),
            codeWhiteSurround = preferences[CODE_WHITE_SURROUND] ?: false,
            codeExtraQuietZone = preferences[CODE_EXTRA_QUIET_ZONE] ?: false,
            codeRotateQuarterTurn = preferences[CODE_ROTATE_QUARTER_TURN] ?: false,
            codeKeepScreenOn = preferences[CODE_KEEP_SCREEN_ON] ?: true,
            sortOrder = preferences[SORT]?.let { runCatching { PassSortOrder.valueOf(it) }.getOrNull() }
                ?: PassSortOrder.DATE_DESC,
            passOrder = preferences[PASS_ORDER]?.let(::decodePassOrder).orEmpty(),
            selectedCategoryId = preferences[SELECTED_CATEGORY_ID],
            categories = categoriesFrom(preferences[CATEGORIES], preferences[DEFAULT_TAGS_INITIALIZED] == true),
            highlightTodayPasses = preferences[HIGHLIGHT_TODAY] ?: true,
            automaticallyMarkPast = preferences[AUTO_MARK_PAST] ?: false,
            offerCalendarAfterImport = preferences[OFFER_CALENDAR] ?: false,
            remindersEnabled = preferences[REMINDERS_ENABLED] ?: false,
            reminderMinutes = preferences[REMINDER_MINUTES_SET]
                ?.mapNotNull(String::toIntOrNull)
                ?.mapTo(mutableSetOf()) { it.coerceIn(0, 10_080) }
                ?: setOf((preferences[REMINDER_MINUTES] ?: 60).coerceIn(0, 10_080)),
            reminderExcludedPassIds = preferences[REMINDER_EXCLUDED_PASS_IDS].orEmpty(),
            reminderLeadMinutesByPass = preferences[REMINDER_LEAD_BY_PASS]?.let(::decodeReminderLeads).orEmpty(),
            reminderExactPassIds = preferences[REMINDER_EXACT_PASS_IDS].orEmpty(),
            pinnedTagIds = preferences[PINNED_TAG_IDS].orEmpty(),
            reminderActionsByPass = preferences[REMINDER_ACTIONS_BY_PASS]?.let(::decodeReminderActions).orEmpty(),
            notificationAccessWindowMinutes = (preferences[NOTIFICATION_ACCESS_WINDOW] ?: 15).coerceIn(0, 120),
            notificationExactTiming = preferences[NOTIFICATION_EXACT_TIMING] ?: false,
            notificationActionsEnabled = preferences[NOTIFICATION_ACTIONS] ?: true,
            notificationLockScreenDetail = preferences[NOTIFICATION_LOCK_SCREEN]?.let {
                runCatching { NotificationLockScreenDetail.valueOf(it) }.getOrNull()
            } ?: NotificationLockScreenDetail.HIDE_SENSITIVE,
            passDetailSectionOrder = preferences[PASS_DETAIL_SECTION_ORDER]
                ?.let(::decodePassDetailSectionOrder)
                ?: defaultPassDetailSectionOrder,
            hiddenPassDetailSections = preferences[HIDDEN_PASS_DETAIL_SECTIONS]
                ?.mapNotNull { value -> runCatching { PassDetailSection.valueOf(value) }.getOrNull() }
                ?.toSet()
                .orEmpty(),
            homeCardSectionOrder = preferences[HOME_CARD_SECTION_ORDER]
                ?.let(::decodeHomeCardSectionOrder)
                ?: defaultHomeCardSectionOrder,
            hiddenHomeCardSections = preferences[HIDDEN_HOME_CARD_SECTIONS]
                ?.mapNotNull { value -> runCatching { HomeCardSection.valueOf(value) }.getOrNull() }
                ?.toSet()
                ?: defaultHiddenHomeCardSections,
            lockAllPasses = preferences[LOCK_ALL_PASSES] ?: false,
            showProtectedPassLockIcon = preferences[SHOW_PROTECTED_PASS_LOCK_ICON] ?: true,
            blurProtectedPassCards = preferences[BLUR_PROTECTED_PASS_CARDS] ?: false,
            separateProtectedPasses = preferences[SEPARATE_PROTECTED_PASSES] ?: false,
            blockScreenshots = preferences[BLOCK_SCREENSHOTS] ?: false,
            trashEnabled = preferences[TRASH_ENABLED] ?: true,
            imageExport = PassExportSettings(
                template = preferences[IMAGE_EXPORT_TEMPLATE]
                    ?.let { runCatching { PassExportTemplate.valueOf(it) }.getOrNull() }
                    ?: PassExportTemplate.TICKET,
                options = PassExportTemplate.entries.associateWith { template ->
                    val keys = imageExportKeys(template)
                    decodePassExportOptions(
                        template,
                        StoredPassExportOptions(
                            preferences[keys.aspectRatio],
                            preferences[keys.orientation],
                            preferences[keys.content],
                            preferences[keys.style],
                        ),
                    )
                },
            ),
            codePassId = preferences[CODE_PASS_ID],
            showCodeHighlights = preferences[SHOW_CODE_HIGHLIGHTS] ?: true,
        )
    }

    override suspend fun setThemeMode(value: ThemeMode) {
        val current = StartupAppearanceStore.read(context)
        StartupAppearanceStore.write(
            context,
            value,
            current.amoledBlackBackground,
            current.dynamicColors,
            current.accentColor,
            current.colorStyle,
        )
        update(THEME, value.name)
    }

    override suspend fun setAmoledBlackBackground(value: Boolean) {
        val current = StartupAppearanceStore.read(context)
        StartupAppearanceStore.write(
            context,
            current.themeMode,
            value,
            current.dynamicColors,
            current.accentColor,
            current.colorStyle,
        )
        update(AMOLED_BLACK_BACKGROUND, value)
    }

    override suspend fun setDynamicColors(value: Boolean) {
        val current = StartupAppearanceStore.read(context)
        // Wallpaper colors take precedence while enabled; the stored seed is kept so turning
        // dynamic colors off restores the previous scheme without a visual jump.
        StartupAppearanceStore.write(
            context,
            current.themeMode,
            current.amoledBlackBackground,
            value,
            current.accentColor,
            current.colorStyle,
        )
        update(DYNAMIC_COLORS, value)
    }

    override suspend fun setPassDynamicColors(value: Boolean) = update(PASS_DYNAMIC_COLORS, value)

    override suspend fun setAccentColor(value: Long?) {
        val current = StartupAppearanceStore.read(context)
        StartupAppearanceStore.write(
            context,
            current.themeMode,
            current.amoledBlackBackground,
            current.dynamicColors,
            value,
            current.colorStyle,
        )
        context.settingsDataStore.edit { preferences ->
            if (value == null) {
                preferences.remove(ACCENT_COLOR)
            } else {
                preferences[ACCENT_COLOR] = value
            }
        }
    }

    override suspend fun setColorStyle(value: ColorStyle) {
        val current = StartupAppearanceStore.read(context)
        StartupAppearanceStore.write(
            context,
            current.themeMode,
            current.amoledBlackBackground,
            current.dynamicColors,
            current.accentColor,
            value,
        )
        update(COLOR_STYLE, value.name)
    }

    override suspend fun setAutomaticBrightness(value: Boolean) = update(AUTOMATIC_BRIGHTNESS, value)
    override suspend fun setCodeSizeStep(value: Int) = update(CODE_SIZE_STEP, value.coerceIn(0, 2))
    override suspend fun setCodeWhiteSurround(value: Boolean) = update(CODE_WHITE_SURROUND, value)
    override suspend fun setCodeExtraQuietZone(value: Boolean) = update(CODE_EXTRA_QUIET_ZONE, value)
    override suspend fun setCodeRotateQuarterTurn(value: Boolean) = update(CODE_ROTATE_QUARTER_TURN, value)
    override suspend fun setCodeKeepScreenOn(value: Boolean) = update(CODE_KEEP_SCREEN_ON, value)
    override suspend fun setSortOrder(value: PassSortOrder) = update(SORT, value.name)
    override suspend fun setPassOrder(value: List<String>) = update(PASS_ORDER, encodePassOrder(value))
    override suspend fun setSelectedCategoryId(value: String?) {
        context.settingsDataStore.edit { preferences ->
            if (value == null) {
                preferences.remove(SELECTED_CATEGORY_ID)
            } else {
                preferences[SELECTED_CATEGORY_ID] = value
            }
        }
    }
    override suspend fun setCategories(value: List<PassCategory>) {
        context.settingsDataStore.edit {
            it[CATEGORIES] = encodeCategories(normalizeCategories(value))
            it[DEFAULT_TAGS_INITIALIZED] = true
        }
    }
    override suspend fun setHighlightTodayPasses(value: Boolean) = update(HIGHLIGHT_TODAY, value)
    override suspend fun setAutomaticallyMarkPast(value: Boolean) = update(AUTO_MARK_PAST, value)
    override suspend fun setOfferCalendarAfterImport(value: Boolean) = update(OFFER_CALENDAR, value)
    override suspend fun setRemindersEnabled(value: Boolean) = update(REMINDERS_ENABLED, value)
    override suspend fun setReminderMinutes(value: Set<Int>) = update(
        REMINDER_MINUTES_SET,
        value.mapTo(mutableSetOf()) { it.coerceIn(0, 10_080).toString() },
    )
    override suspend fun setReminderExcludedPassIds(value: Set<String>) = update(
        REMINDER_EXCLUDED_PASS_IDS,
        value,
    )
    override suspend fun setReminderLeadMinutesByPass(value: Map<String, Int>) = update(
        REMINDER_LEAD_BY_PASS,
        encodeReminderLeads(value),
    )
    override suspend fun setReminderExactPassIds(value: Set<String>) = update(REMINDER_EXACT_PASS_IDS, value)
    override suspend fun setPinnedTagIds(value: Set<String>) = update(PINNED_TAG_IDS, value)
    override suspend fun setReminderActionsByPass(value: Map<String, Set<NotificationAction>>) =
        update(REMINDER_ACTIONS_BY_PASS, encodeReminderActions(value))
    override suspend fun setNotificationAccessWindowMinutes(value: Int) =
        update(NOTIFICATION_ACCESS_WINDOW, value.coerceIn(0, 120))
    override suspend fun setNotificationExactTiming(value: Boolean) = update(NOTIFICATION_EXACT_TIMING, value)
    override suspend fun setNotificationActionsEnabled(value: Boolean) = update(NOTIFICATION_ACTIONS, value)
    override suspend fun setNotificationLockScreenDetail(value: NotificationLockScreenDetail) =
        update(NOTIFICATION_LOCK_SCREEN, value.name)
    override suspend fun setPassDetailLayout(order: List<PassDetailSection>, hidden: Set<PassDetailSection>) {
        context.settingsDataStore.edit {
            it[PASS_DETAIL_SECTION_ORDER] = encodePassDetailSectionOrder(order)
            it[HIDDEN_PASS_DETAIL_SECTIONS] = hidden.mapTo(mutableSetOf()) { section -> section.name }
        }
    }

    override suspend fun setHomeCardLayout(order: List<HomeCardSection>, hidden: Set<HomeCardSection>) {
        context.settingsDataStore.edit {
            it[HOME_CARD_SECTION_ORDER] = encodeHomeCardSectionOrder(order)
            it[HIDDEN_HOME_CARD_SECTIONS] = hidden.mapTo(mutableSetOf()) { section -> section.name }
        }
    }

    override suspend fun movePassDetailSection(section: PassDetailSection, offset: Int) {
        context.settingsDataStore.edit { preferences ->
            val order = preferences[PASS_DETAIL_SECTION_ORDER]
                ?.let(::decodePassDetailSectionOrder)
                ?: defaultPassDetailSectionOrder
            preferences[PASS_DETAIL_SECTION_ORDER] = encodePassDetailSectionOrder(order.move(section, offset))
        }
    }

    override suspend fun setPassDetailSectionVisible(section: PassDetailSection, visible: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[HIDDEN_PASS_DETAIL_SECTIONS] = preferences[HIDDEN_PASS_DETAIL_SECTIONS]
                .orEmpty()
                .withVisibility(section.name, visible)
        }
    }

    override suspend fun moveHomeCardSection(section: HomeCardSection, offset: Int) {
        context.settingsDataStore.edit { preferences ->
            val order = preferences[HOME_CARD_SECTION_ORDER]
                ?.let(::decodeHomeCardSectionOrder)
                ?: defaultHomeCardSectionOrder
            preferences[HOME_CARD_SECTION_ORDER] = encodeHomeCardSectionOrder(order.move(section, offset))
        }
    }

    override suspend fun setHomeCardSectionVisible(section: HomeCardSection, visible: Boolean) {
        context.settingsDataStore.edit { preferences ->
            val hidden = preferences[HIDDEN_HOME_CARD_SECTIONS] ?: defaultHiddenHomeCardSections.mapTo(mutableSetOf()) { it.name }
            preferences[HIDDEN_HOME_CARD_SECTIONS] = hidden.withVisibility(section.name, visible)
        }
    }

    override suspend fun setLockAllPasses(value: Boolean) = update(LOCK_ALL_PASSES, value)
    override suspend fun setShowProtectedPassLockIcon(value: Boolean) = update(SHOW_PROTECTED_PASS_LOCK_ICON, value)
    override suspend fun setBlurProtectedPassCards(value: Boolean) = update(BLUR_PROTECTED_PASS_CARDS, value)
    override suspend fun setSeparateProtectedPasses(value: Boolean) = update(SEPARATE_PROTECTED_PASSES, value)
    override suspend fun setBlockScreenshots(value: Boolean) = update(BLOCK_SCREENSHOTS, value)
    override suspend fun setTrashEnabled(value: Boolean) = update(TRASH_ENABLED, value)

    override suspend fun setImageExportTemplate(value: PassExportTemplate) {
        context.settingsDataStore.edit { it[IMAGE_EXPORT_TEMPLATE] = value.name }
    }

    override suspend fun setImageExportOptions(template: PassExportTemplate, value: PassImageExportOptions) {
        val keys = imageExportKeys(template)
        context.settingsDataStore.edit {
            it[keys.aspectRatio] = value.aspectRatio.name
            it[keys.orientation] = value.orientation.name
            it[keys.content] = encodePassImageContent(value.content)
            it[keys.style] = encodePassExportStyle(value)
        }
    }

    override suspend fun setCodePassId(value: String?) {
        context.settingsDataStore.edit { preferences ->
            if (value == null) {
                preferences.remove(CODE_PASS_ID)
            } else {
                preferences[CODE_PASS_ID] = value
            }
        }
    }

    override suspend fun setShowCodeHighlights(value: Boolean) = update(SHOW_CODE_HIGHLIGHTS, value)

    private suspend fun <T> update(key: androidx.datastore.preferences.core.Preferences.Key<T>, value: T) {
        context.settingsDataStore.edit { it[key] = value }
    }

    private companion object {
        val THEME = stringPreferencesKey("theme")
        // Legacy key that held the removed AccentPalette enum name. Read-only for migration.
        val ACCENT = stringPreferencesKey("accent_palette")
        val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        val PASS_DYNAMIC_COLORS = booleanPreferencesKey("pass_dynamic_colors")
        val ACCENT_COLOR = longPreferencesKey("accent_color")
        val COLOR_STYLE = stringPreferencesKey("color_style")
        val AMOLED_BLACK_BACKGROUND = booleanPreferencesKey("amoled_black_background")
        val AUTOMATIC_BRIGHTNESS = booleanPreferencesKey("automatic_brightness")
        val CODE_SIZE_STEP = intPreferencesKey("code_size_step")
        val CODE_WHITE_SURROUND = booleanPreferencesKey("code_white_surround")
        val CODE_EXTRA_QUIET_ZONE = booleanPreferencesKey("code_extra_quiet_zone")
        val CODE_ROTATE_QUARTER_TURN = booleanPreferencesKey("code_rotate_quarter_turn")
        val CODE_KEEP_SCREEN_ON = booleanPreferencesKey("code_keep_screen_on")
        val SORT = stringPreferencesKey("sort_order")
        val PASS_ORDER = stringPreferencesKey("pass_order")
        val SELECTED_CATEGORY_ID = stringPreferencesKey("selected_category_id")
        val CATEGORIES = stringPreferencesKey("categories")
        val DEFAULT_TAGS_INITIALIZED = booleanPreferencesKey("default_tags_initialized")
        val HIGHLIGHT_TODAY = booleanPreferencesKey("highlight_today_passes")
        val AUTO_MARK_PAST = booleanPreferencesKey("automatically_mark_past")
        val OFFER_CALENDAR = booleanPreferencesKey("offer_calendar_after_import")
        val REMINDERS_ENABLED = booleanPreferencesKey("reminders_enabled")
        val REMINDER_MINUTES = intPreferencesKey("default_reminder_minutes")
        val REMINDER_MINUTES_SET = stringSetPreferencesKey("reminder_minutes")
        val REMINDER_EXCLUDED_PASS_IDS = stringSetPreferencesKey("reminder_excluded_pass_ids")
        val REMINDER_LEAD_BY_PASS = stringPreferencesKey("reminder_lead_minutes_by_pass")
        val REMINDER_EXACT_PASS_IDS = stringSetPreferencesKey("reminder_exact_pass_ids")
        val PINNED_TAG_IDS = stringSetPreferencesKey("pinned_tag_ids")
        val REMINDER_ACTIONS_BY_PASS = stringPreferencesKey("reminder_actions_by_pass")
        val NOTIFICATION_ACCESS_WINDOW = intPreferencesKey("notification_access_window_minutes")
        val NOTIFICATION_EXACT_TIMING = booleanPreferencesKey("notification_exact_timing")
        val NOTIFICATION_ACTIONS = booleanPreferencesKey("notification_actions_enabled")
        val NOTIFICATION_LOCK_SCREEN = stringPreferencesKey("notification_lock_screen_detail")
        val PASS_DETAIL_SECTION_ORDER = stringPreferencesKey("pass_detail_section_order")
        val HIDDEN_PASS_DETAIL_SECTIONS = stringSetPreferencesKey("hidden_pass_detail_sections")
        val HOME_CARD_SECTION_ORDER = stringPreferencesKey("home_card_section_order")
        val HIDDEN_HOME_CARD_SECTIONS = stringSetPreferencesKey("hidden_home_card_sections")
        val LOCK_ALL_PASSES = booleanPreferencesKey("lock_all_passes")
        val SHOW_PROTECTED_PASS_LOCK_ICON = booleanPreferencesKey("show_protected_pass_lock_icon")
        val BLUR_PROTECTED_PASS_CARDS = booleanPreferencesKey("blur_protected_pass_cards")
        val SEPARATE_PROTECTED_PASSES = booleanPreferencesKey("separate_protected_passes")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
        val TRASH_ENABLED = booleanPreferencesKey("trash_enabled")
        val IMAGE_EXPORT_TEMPLATE = stringPreferencesKey("image_export_template")

        private class ImageExportKeys(
            val aspectRatio: Preferences.Key<String>,
            val orientation: Preferences.Key<String>,
            val content: Preferences.Key<Set<String>>,
            val style: Preferences.Key<Set<String>>,
        )

        // The Ticket template keeps the keys of the single export layout from older versions, so stored options survive.
        private fun imageExportKeys(template: PassExportTemplate): ImageExportKeys {
            val prefix = if (template == PassExportTemplate.TICKET) "image_export" else "image_export_${template.name.lowercase()}"
            return ImageExportKeys(
                stringPreferencesKey("${prefix}_aspect_ratio"),
                stringPreferencesKey("${prefix}_orientation"),
                stringSetPreferencesKey("${prefix}_content"),
                stringSetPreferencesKey("${prefix}_style"),
            )
        }
        val CODE_PASS_ID = stringPreferencesKey("code_pass_id")
        val SHOW_CODE_HIGHLIGHTS = booleanPreferencesKey("show_code_highlights")
    }
}

private fun encodePassOrder(values: List<String>) = JSONArray(values.filter(String::isNotBlank).distinct()).toString()

private fun decodePassOrder(value: String): List<String> = runCatching {
    val json = JSONArray(value)
    buildList { repeat(json.length()) { index -> add(json.getString(index)) } }
}.getOrDefault(emptyList())

private fun encodePassDetailSectionOrder(values: List<PassDetailSection>) =
    JSONArray(normalizePassDetailSectionOrder(values).map(PassDetailSection::name)).toString()

private fun decodePassDetailSectionOrder(value: String): List<PassDetailSection> = runCatching {
    val json = JSONArray(value)
    normalizePassDetailSectionOrder(
        buildList {
            repeat(json.length()) { index ->
                runCatching { PassDetailSection.valueOf(json.getString(index)) }.getOrNull()?.let(::add)
            }
        },
    )
}.getOrDefault(defaultPassDetailSectionOrder)

private fun encodeHomeCardSectionOrder(values: List<HomeCardSection>) =
    JSONArray(normalizeHomeCardSectionOrder(values).map(HomeCardSection::name)).toString()

private fun decodeHomeCardSectionOrder(value: String): List<HomeCardSection> = runCatching {
    val json = JSONArray(value)
    normalizeHomeCardSectionOrder(
        buildList {
            repeat(json.length()) { index ->
                runCatching { HomeCardSection.valueOf(json.getString(index)) }.getOrNull()?.let(::add)
            }
        },
    )
}.getOrDefault(defaultHomeCardSectionOrder)

private fun encodeReminderLeads(values: Map<String, Int>) = JSONObject().apply {
    values.forEach { (passId, minutes) ->
        if (passId.isNotBlank()) put(passId, minutes.coerceIn(0, 10_080))
    }
}.toString()

private fun decodeReminderLeads(value: String): Map<String, Int> = runCatching {
    val json = JSONObject(value)
    buildMap {
        json.keys().forEach { passId -> put(passId, json.getInt(passId).coerceIn(0, 10_080)) }
    }
}.getOrDefault(emptyMap())

private fun encodeReminderActions(values: Map<String, Set<NotificationAction>>) = JSONObject().apply {
    values.filterKeys(String::isNotBlank).forEach { (passId, actions) ->
        put(passId, JSONArray(actions.map(NotificationAction::name)))
    }
}.toString()

private fun decodeReminderActions(value: String): Map<String, Set<NotificationAction>> = runCatching {
    val json = JSONObject(value)
    buildMap {
        json.keys().forEach { passId ->
            val actions = json.getJSONArray(passId)
            put(passId, buildSet {
                repeat(actions.length()) { index ->
                    runCatching { NotificationAction.valueOf(actions.getString(index)) }.getOrNull()?.let(::add)
                }
            })
        }
    }
}.getOrDefault(emptyMap())

private fun encodeCategories(categories: List<PassCategory>) = JSONArray().apply {
    categories.forEach { category ->
        put(
            JSONObject()
                .put("id", category.id)
                .put("name", category.name)
                .put("colorArgb", category.colorArgb)
                .put("role", category.role.name)
                .put("icon", category.icon),
        )
    }
}.toString()

private fun decodeCategories(value: String): List<PassCategory>? = runCatching {
    val array = JSONArray(value)
    buildList {
        repeat(array.length()) { index ->
            val item = array.getJSONObject(index)
            add(
                PassCategory(
                    id = item.getString("id"),
                    name = item.getString("name"),
                    colorArgb = item.getLong("colorArgb"),
                    role = item.optString("role")
                        .takeIf(String::isNotBlank)
                        ?.let(PassCategoryRole::valueOf)
                        ?: PassCategoryRole.CUSTOM,
                    icon = item.optString("icon").ifBlank { "label" },
                ),
            )
        }
    }
}.getOrNull()

internal fun categoriesFrom(encoded: String?, defaultsInitialized: Boolean): List<PassCategory> {
    val stored = encoded?.let(::decodeCategories)?.let(::normalizeCategories) ?: return defaultPassCategories
    return if (defaultsInitialized || stored.any { it.role == PassCategoryRole.CUSTOM }) {
        stored
    } else {
        normalizeCategories(stored + recommendedPassTags)
    }
}

private fun normalizeCategories(categories: List<PassCategory>): List<PassCategory> {
    val systemById = builtInPassCategories.associateBy(PassCategory::id)
    val normalized = categories.mapNotNull { category ->
        val id = category.id.trim()
        val name = category.name.trim()
        if (id.isEmpty() || name.isEmpty()) null else category.copy(
            id = id,
            name = name,
            role = systemById[id]?.role ?: PassCategoryRole.CUSTOM,
        )
    }.distinctBy(PassCategory::id).toMutableList()
    val roles = normalized.mapTo(mutableSetOf(), PassCategory::role)
    builtInPassCategories.filterNot { it.role in roles }.forEach(normalized::add)
    return normalized
}
