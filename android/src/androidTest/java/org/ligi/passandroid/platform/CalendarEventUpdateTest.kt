package org.ligi.passandroid.platform

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.TimeZone

private const val ACCOUNT = "passtick-test"
private const val HOUR = 3_600_000L
private const val BEGIN = 1_900_000_000_000L
private const val MIDNIGHT_UTC = BEGIN - BEGIN % (24 * HOUR)

class CalendarEventUpdateTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val resolver get() = context.contentResolver
    private val actions = AndroidPlatformActions(context)
    private var writableId = 0L
    private var readOnlyId = 0L

    @Before
    fun setUp() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission(context.packageName, Manifest.permission.READ_CALENDAR)
        automation.grantRuntimePermission(context.packageName, Manifest.permission.WRITE_CALENDAR)
        writableId = createCalendar("writable", Calendars.CAL_ACCESS_OWNER)
        readOnlyId = createCalendar("read-only", Calendars.CAL_ACCESS_READ)
    }

    @After
    fun tearDown() {
        resolver.delete(syncAdapter(Calendars.CONTENT_URI), "${Calendars.ACCOUNT_NAME} = ?", arrayOf(ACCOUNT))
    }

    @Test
    fun findsAndMovesTheEventOfThePass() {
        val id = addEvent("Note before\nOpen pass: passtick://pass/abc_1.\nNote after") {
            put(Events.DTSTART, MIDNIGHT_UTC)
            put(Events.DTEND, MIDNIGHT_UTC + 24 * HOUR)
            put(Events.ALL_DAY, 1)
            put(Events.TITLE, "Own title")
        }

        assertThat(actions.findCalendarEvents("abc_1"))
            .containsExactly(CalendarEventRef(id, MIDNIGHT_UTC, MIDNIGHT_UTC + 24 * HOUR))
        assertThat(actions.isCalendarEventPresent("abc_1", MIDNIGHT_UTC)).isTrue()
        assertThat(actions.isCalendarEventPresent("abc_1", MIDNIGHT_UTC + HOUR)).isFalse()
        assertThat(actions.updateCalendarEvents(listOf(id), BEGIN + 24 * HOUR, BEGIN + 26 * HOUR)).isTrue()

        assertThat(actions.findCalendarEvents("abc_1"))
            .containsExactly(CalendarEventRef(id, BEGIN + 24 * HOUR, BEGIN + 26 * HOUR))
        resolver.query(
            ContentUris.withAppendedId(Events.CONTENT_URI, id),
            arrayOf(Events.TITLE, Events.ALL_DAY, Events.DESCRIPTION, Events.EVENT_TIMEZONE),
            null,
            null,
            null,
        )!!.use {
            assertThat(it.moveToFirst()).isTrue()
            assertThat(it.getString(0)).isEqualTo("Own title")
            assertThat(it.getInt(1)).isZero
            assertThat(it.getString(2)).contains("Note after")
            assertThat(it.getString(3)).isEqualTo(TimeZone.getDefault().id)
        }
        assertThat(actions.isCalendarEventPresent("abc_1", BEGIN + 24 * HOUR)).isTrue()
    }

    @Test
    fun updatesTheOtherEventsAfterAFailedOne() {
        val id = addEvent("Open pass: passtick://pass/abc_1")

        assertThat(actions.updateCalendarEvents(listOf(Long.MAX_VALUE, id), BEGIN + HOUR, BEGIN + 2 * HOUR)).isFalse()

        assertThat(actions.findCalendarEvents("abc_1"))
            .containsExactly(CalendarEventRef(id, BEGIN + HOUR, BEGIN + 2 * HOUR))
    }

    @Test
    fun ignoresOtherPassesAndEventsThatItMustNotChange() {
        addEvent("Open pass: passtick://pass/abc_12")
        addEvent("Open pass: passtick://pass/abcX1")
        addEvent("Open pass: passtick://pass/abc_1.2")
        addEvent("Open pass: passtick://pass/abc_1", calendarId = readOnlyId)
        addEvent("Open pass: passtick://pass/abc_1") {
            remove(Events.DTEND)
            put(Events.DURATION, "PT1H")
            put(Events.RRULE, "FREQ=DAILY;COUNT=2")
        }
        val deleted = addEvent("Open pass: passtick://pass/abc_1")
        resolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, deleted), null, null)

        assertThat(actions.findCalendarEvents("abc_1")).isEmpty()
    }

    @Test
    fun presenceUsesTheExactPassLink() {
        addEvent("Open pass: passtick://pass/abc_12")
        val deleted = addEvent("Open pass: passtick://pass/abc_1")
        resolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, deleted), null, null)

        assertThat(actions.isCalendarEventPresent("abc_1", BEGIN)).isFalse()
    }

    private fun createCalendar(name: String, access: Int): Long {
        val values = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, ACCOUNT)
            put(Calendars.ACCOUNT_TYPE, android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, name)
            put(Calendars.CALENDAR_DISPLAY_NAME, name)
            put(Calendars.CALENDAR_ACCESS_LEVEL, access)
            put(Calendars.OWNER_ACCOUNT, ACCOUNT)
        }
        return ContentUris.parseId(resolver.insert(syncAdapter(Calendars.CONTENT_URI), values)!!)
    }

    private fun addEvent(description: String, calendarId: Long = writableId, extra: ContentValues.() -> Unit = {}): Long {
        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, calendarId)
            put(Events.DTSTART, BEGIN)
            put(Events.DTEND, BEGIN + HOUR)
            put(Events.EVENT_TIMEZONE, "UTC")
            put(Events.DESCRIPTION, description)
            extra()
        }
        return ContentUris.parseId(resolver.insert(Events.CONTENT_URI, values)!!)
    }

    // Only a sync adapter can create a calendar.
    private fun syncAdapter(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(android.provider.CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, ACCOUNT)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()
}
