package org.ligi.passandroid.repository

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Test
import org.ligi.passandroid.model.comparator.PassSortOrder
import org.ligi.passandroid.reminder.NotificationLockScreenDetail
import org.ligi.passandroid.reminder.NotificationAction

class DataStoreSettingsRepositoryTest {
    @Test
    fun persistsEveryApplicationSetting() {
        runBlocking {
            val repository = DataStoreSettingsRepository(
                InstrumentationRegistry.getInstrumentation().targetContext,
            )
            repository.setThemeMode(ThemeMode.DARK)
            repository.setAmoledBlackBackground(true)
            repository.setDynamicColors(false)
            repository.setAccentColor(0xFF006C4CL)
            repository.setColorStyle(ColorStyle.VIBRANT)
            repository.setAutomaticBrightness(false)
            repository.setCodeSizeStep(2)
            repository.setCodeWhiteSurround(true)
            repository.setCodeExtraQuietZone(true)
            repository.setCodeRotateQuarterTurn(true)
            repository.setCodeKeepScreenOn(false)
            repository.setSortOrder(PassSortOrder.TYPE)
            repository.setPassOrder(listOf("pass-3", "pass-1"))
            repository.setSelectedCategoryId("archive")
            val categories = defaultPassCategories + PassCategory("personal", "Personal", 0xFF006C4C)
            repository.setCategories(categories)
            repository.setHighlightTodayPasses(false)
            repository.setAutomaticallyMarkPast(true)
            repository.setOfferCalendarAfterImport(true)
            repository.setRemindersEnabled(true)
            repository.setReminderMinutes(setOf(15, 30))
            repository.setReminderExcludedPassIds(setOf("pass-2"))
            repository.setReminderLeadMinutesByPass(mapOf("pass-3" to 45))
            repository.setReminderExactPassIds(setOf("pass-4"))
            repository.setReminderActionsByPass(mapOf("pass-3" to setOf(NotificationAction.OPEN_CODE)))
            repository.setNotificationAccessWindowMinutes(30)
            repository.setNotificationExactTiming(true)
            repository.setNotificationActionsEnabled(false)
            repository.setNotificationLockScreenDetail(NotificationLockScreenDetail.HIDDEN)
            repository.setPassDetailLayout(
                listOf(PassDetailSection.BARCODE, PassDetailSection.ARTWORK),
                setOf(PassDetailSection.ARTWORK),
            )
            repository.setHomeCardLayout(
                defaultHomeCardSectionOrder,
                setOf(HomeCardSection.CREATOR),
            )
            repository.setLockAllPasses(true)
            repository.setShowProtectedPassLockIcon(true)
            repository.setBlurProtectedPassCards(true)
            repository.setSeparateProtectedPasses(true)
            repository.setBlockScreenshots(true)
            repository.setTrashEnabled(false)
            val imageExportOptions = PassImageExportOptions(
                aspectRatio = PassImageAspectRatio.RATIO_4_5,
                orientation = PassImageOrientation.LANDSCAPE,
                content = PassImageContent(artwork = false, barcode = false),
            )
            val sheetOptions = PassExportTemplate.SHEET.defaultOptions.copy(
                aspectRatio = PassImageAspectRatio.LETTER,
                monochrome = true,
            )
            repository.setImageExportOptions(PassExportTemplate.TICKET, imageExportOptions)
            repository.setImageExportOptions(PassExportTemplate.SHEET, sheetOptions)
            repository.setImageExportTemplate(PassExportTemplate.SHEET)
            repository.setCodePassId("pass-1")

            val restored = repository.settings.first {
                it.themeMode == ThemeMode.DARK && it.amoledBlackBackground && !it.automaticBrightness &&
                    !it.dynamicColors && it.accentColor == 0xFF006C4CL && it.colorStyle == ColorStyle.VIBRANT &&
                    it.codeSizeStep == 2 && it.codeWhiteSurround && it.codeExtraQuietZone &&
                    it.codeRotateQuarterTurn && !it.codeKeepScreenOn &&
                    it.sortOrder == PassSortOrder.TYPE && it.passOrder == listOf("pass-3", "pass-1") &&
                    it.selectedCategoryId == "archive" &&
                    it.categories == categories &&
                    !it.highlightTodayPasses && it.automaticallyMarkPast && it.offerCalendarAfterImport &&
                    it.remindersEnabled && it.reminderMinutes == setOf(15, 30) &&
                    it.reminderExcludedPassIds == setOf("pass-2") &&
                    it.reminderLeadMinutesByPass == mapOf("pass-3" to 45) &&
                    it.reminderExactPassIds == setOf("pass-4") &&
                    it.reminderActionsByPass == mapOf("pass-3" to setOf(NotificationAction.OPEN_CODE)) &&
                    it.notificationAccessWindowMinutes == 30 && it.notificationExactTiming &&
                    !it.notificationActionsEnabled &&
                    it.notificationLockScreenDetail == NotificationLockScreenDetail.HIDDEN &&
                    it.lockAllPasses && it.showProtectedPassLockIcon &&
                    it.blurProtectedPassCards && it.separateProtectedPasses && it.blockScreenshots &&
                    !it.trashEnabled &&
                    it.imageExport.template == PassExportTemplate.SHEET &&
                    it.imageExport.optionsFor(PassExportTemplate.TICKET) == imageExportOptions &&
                    it.imageExport.optionsFor(PassExportTemplate.SHEET) == sheetOptions &&
                    it.imageExport.optionsFor(PassExportTemplate.CODE) == PassExportTemplate.CODE.defaultOptions &&
                    it.codePassId == "pass-1" &&
                    it.passDetailSectionOrder == listOf(
                        PassDetailSection.BARCODE,
                        PassDetailSection.ARTWORK,
                        PassDetailSection.FIELDS,
                        PassDetailSection.LOCATIONS,
                    ) && it.hiddenPassDetailSections == setOf(PassDetailSection.ARTWORK)
            }

            assertThat(restored).isEqualTo(
                AppSettings(
                    ThemeMode.DARK,
                    amoledBlackBackground = true,
                    dynamicColors = false,
                    accentColor = 0xFF006C4CL,
                    colorStyle = ColorStyle.VIBRANT,
                    automaticBrightness = false,
                    codeSizeStep = 2,
                    codeWhiteSurround = true,
                    codeExtraQuietZone = true,
                    codeRotateQuarterTurn = true,
                    codeKeepScreenOn = false,
                    sortOrder = PassSortOrder.TYPE,
                    passOrder = listOf("pass-3", "pass-1"),
                    selectedCategoryId = "archive",
                    categories = categories,
                    highlightTodayPasses = false,
                    automaticallyMarkPast = true,
                    offerCalendarAfterImport = true,
                    remindersEnabled = true,
                    reminderMinutes = setOf(15, 30),
                    reminderExcludedPassIds = setOf("pass-2"),
                    reminderLeadMinutesByPass = mapOf("pass-3" to 45),
                    reminderExactPassIds = setOf("pass-4"),
                    reminderActionsByPass = mapOf("pass-3" to setOf(NotificationAction.OPEN_CODE)),
                    notificationAccessWindowMinutes = 30,
                    notificationExactTiming = true,
                    notificationActionsEnabled = false,
                    notificationLockScreenDetail = NotificationLockScreenDetail.HIDDEN,
                    passDetailSectionOrder = listOf(
                        PassDetailSection.BARCODE,
                        PassDetailSection.ARTWORK,
                        PassDetailSection.FIELDS,
                        PassDetailSection.LOCATIONS,
                    ),
                    hiddenPassDetailSections = setOf(PassDetailSection.ARTWORK),
                    hiddenHomeCardSections = setOf(HomeCardSection.CREATOR),
                    lockAllPasses = true,
                    showProtectedPassLockIcon = true,
                    blurProtectedPassCards = true,
                    separateProtectedPasses = true,
                    blockScreenshots = true,
                    trashEnabled = false,
                    imageExport = PassExportSettings(
                        PassExportTemplate.SHEET,
                        PassExportTemplate.entries.associateWith { it.defaultOptions } +
                            mapOf(PassExportTemplate.TICKET to imageExportOptions, PassExportTemplate.SHEET to sheetOptions),
                    ),
                    codePassId = "pass-1",
                ),
            )
        }
    }

    @Test
    fun enablingDynamicColorsKeepsTheSeedColor() {
        runBlocking {
            val repository = DataStoreSettingsRepository(
                InstrumentationRegistry.getInstrumentation().targetContext,
            )
            repository.setDynamicColors(false)
            repository.setAccentColor(0xFF006C4CL)
            repository.setDynamicColors(true)

            val restored = repository.settings.first { it.dynamicColors && it.accentColor != null }

            assertThat(restored.dynamicColors).isTrue()
            assertThat(restored.accentColor).isEqualTo(0xFF006C4CL)
        }
    }

    @Test
    fun hiddenCodeHighlightsStayHiddenForANewRepository() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            DataStoreSettingsRepository(context).setShowCodeHighlights(false)

            assertThat(DataStoreSettingsRepository(context).settings.first().showCodeHighlights).isFalse()
        }
    }

    @After
    fun resetSettings() {
        runBlocking {
            val repository = DataStoreSettingsRepository(
                InstrumentationRegistry.getInstrumentation().targetContext,
            )
            repository.setShowCodeHighlights(true)
            repository.setThemeMode(ThemeMode.SYSTEM)
            repository.setAmoledBlackBackground(false)
            repository.setDynamicColors(true)
            repository.setAccentColor(null)
            repository.setColorStyle(ColorStyle.TONAL_SPOT)
            repository.setAutomaticBrightness(true)
            repository.setCodeSizeStep(1)
            repository.setCodeWhiteSurround(false)
            repository.setCodeExtraQuietZone(false)
            repository.setCodeRotateQuarterTurn(false)
            repository.setCodeKeepScreenOn(true)
            repository.setSortOrder(PassSortOrder.DATE_DESC)
            repository.setPassOrder(emptyList())
            repository.setSelectedCategoryId(null)
            repository.setCategories(defaultPassCategories)
            repository.setHighlightTodayPasses(true)
            repository.setAutomaticallyMarkPast(false)
            repository.setOfferCalendarAfterImport(false)
            repository.setRemindersEnabled(false)
            repository.setReminderMinutes(setOf(60))
            repository.setReminderExcludedPassIds(emptySet())
            repository.setReminderLeadMinutesByPass(emptyMap())
            repository.setReminderExactPassIds(emptySet())
            repository.setReminderActionsByPass(emptyMap())
            repository.setNotificationAccessWindowMinutes(15)
            repository.setNotificationExactTiming(false)
            repository.setNotificationActionsEnabled(true)
            repository.setNotificationLockScreenDetail(NotificationLockScreenDetail.HIDE_SENSITIVE)
            repository.setPassDetailLayout(defaultPassDetailSectionOrder, emptySet())
            repository.setHomeCardLayout(defaultHomeCardSectionOrder, defaultHiddenHomeCardSections)
            repository.setLockAllPasses(false)
            repository.setShowProtectedPassLockIcon(true)
            repository.setBlurProtectedPassCards(false)
            repository.setSeparateProtectedPasses(false)
            repository.setBlockScreenshots(false)
            repository.setTrashEnabled(true)
            PassExportTemplate.entries.forEach { repository.setImageExportOptions(it, it.defaultOptions) }
            repository.setImageExportTemplate(PassExportTemplate.TICKET)
            repository.setCodePassId(null)
        }
    }
}
