package org.ligi.passandroid.platform

import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import org.ligi.passandroid.R
import org.ligi.passandroid.functions.createIntent
import org.ligi.passandroid.functions.CalendarEvent
import org.ligi.passandroid.navigation.passDeepLink
import org.ligi.passandroid.export.PassExportRequest
import org.ligi.passandroid.export.PassPart
import org.ligi.passandroid.repository.PassExportFormat
import org.ligi.passandroid.repository.partFileName
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.printing.doPrint
import androidx.core.net.toUri
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.util.TimeZone

data class PlatformLocation(
    val address: String?,
    val latitude: Double?,
    val longitude: Double?,
)

data class CalendarEventRef(val id: Long, val beginTimeMillis: Long, val endTimeMillis: Long)

interface PlatformActions {
    fun addToCalendar(event: CalendarEvent)
    fun addToCalendarAutomatically(event: CalendarEvent): Boolean
    /** True when an event that links to the pass starts at this time. */
    fun isCalendarEventPresent(passId: String, beginTimeMillis: Long): Boolean = false
    /** Editable single events that link to the pass, at any time. Empty without READ_CALENDAR. */
    fun findCalendarEvents(passId: String): List<CalendarEventRef>
    /** Moves the events. False when one of them did not change. */
    fun updateCalendarEvents(eventIds: List<Long>, beginTimeMillis: Long, endTimeMillis: Long): Boolean
    /** Several URIs give one share with read access to each of them. */
    fun share(uris: List<Uri>, mimeType: String)
    fun printDocument(jobName: String, pdf: File)
    fun openLocation(location: PlatformLocation)
    fun openUrl(url: String)
    /** Writes the export into the share cache and returns the file. Several passes need the PDF format. */
    fun exportFile(passes: List<PassUiModel>, request: PassExportRequest): File
    /** Shares one file for each part. */
    fun shareExport(parts: Map<PassPart, PassUiModel>, request: PassExportRequest)

    // Wallpaper-derived accent color, or null when the platform has no dynamic colors.
    fun systemAccentColor(): Long? = null
}

class AndroidPlatformActions(
    private val context: Context,
    private val activityProvider: () -> Context? = { null },
) : PlatformActions {
    override fun addToCalendar(event: CalendarEvent) {
        context.startActivity(createIntent(event).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun addToCalendarAutomatically(event: CalendarEvent): Boolean {
        val calendarId = findWritableCalendarId() ?: return false
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.DTSTART, event.beginTimeMillis)
            put(CalendarContract.Events.DTEND, event.endTimeMillis)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.TITLE, event.title)
            put(CalendarContract.Events.EVENT_LOCATION, event.location)
            put(CalendarContract.Events.DESCRIPTION, event.description)
        }
        return context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values) != null
    }

    override fun isCalendarEventPresent(passId: String, beginTimeMillis: Long): Boolean =
        eventsByPassLink(passId, "${CalendarContract.Events.DTSTART} = ?", beginTimeMillis.toString()).isNotEmpty()

    override fun findCalendarEvents(passId: String): List<CalendarEventRef> = eventsByPassLink(
        passId,
        "${CalendarContract.Events.RRULE} IS NULL AND " +
            "${CalendarContract.Events.RDATE} IS NULL AND " +
            "${CalendarContract.Events.ORIGINAL_ID} IS NULL AND " +
            "${CalendarContract.Events.CALENDAR_ACCESS_LEVEL} >= ?",
        CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString(),
    )

    /** Events whose description contains the link of the pass. Empty without READ_CALENDAR. */
    private fun eventsByPassLink(passId: String, filter: String, filterArg: String): List<CalendarEventRef> {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val link = passDeepLink(passId).toString()
        // LIKE also matches a longer pass id, so the pattern rejects more id characters after the link.
        val exactLink = Regex(Regex.escape(link) + "(?![\\w%~-]|\\.\\w)")
        val escaped = link.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.DESCRIPTION,
            ),
            "${CalendarContract.Events.DESCRIPTION} LIKE ? ESCAPE '\\' AND " +
                "${CalendarContract.Events.DELETED} = 0 AND " + filter,
            arrayOf("%$escaped%", filterArg),
            null,
        )?.use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor else null }
                .filter { exactLink.containsMatchIn(it.getString(3)) }
                .map { CalendarEventRef(it.getLong(0), it.getLong(1), it.getLong(2)) }
                .toList()
        }.orEmpty()
    }

    override fun updateCalendarEvents(eventIds: List<Long>, beginTimeMillis: Long, endTimeMillis: Long): Boolean {
        val values = ContentValues().apply {
            put(CalendarContract.Events.DTSTART, beginTimeMillis)
            put(CalendarContract.Events.DTEND, endTimeMillis)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.ALL_DAY, 0)
        }
        // Each event gets its attempt, so one failure does not stop the others.
        return eventIds.map { id ->
            val event = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id)
            runCatching { context.contentResolver.update(event, values, null, null) == 1 }.getOrDefault(false)
        }.all { it }
    }

    private fun findWritableCalendarId(): Long? = context.contentResolver.query(
        CalendarContract.Calendars.CONTENT_URI,
        arrayOf(CalendarContract.Calendars._ID),
        "${CalendarContract.Calendars.VISIBLE} = 1 AND " +
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
        arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
        "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars._ID} ASC",
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getLong(0) else null
    }

    override fun share(uris: List<Uri>, mimeType: String) {
        val shareIntent = createShareIntent(uris, mimeType)
        context.startActivity(Intent.createChooser(shareIntent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun printDocument(jobName: String, pdf: File) =
        doPrint(activityProvider() ?: context, jobName, pdf)

    override fun openLocation(location: PlatformLocation) {
        context.startActivity(createLocationIntent(location).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun openUrl(url: String) {
        context.startActivity(createUrlIntent(url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun exportFile(passes: List<PassUiModel>, request: PassExportRequest): File =
        cacheExport(passes, request, passes.first().id)

    private fun cacheExport(passes: List<PassUiModel>, request: PassExportRequest, name: String): File {
        val format = request.options.format
        val file = File(context.cacheDir, "share/$name.${PassImageExporter.extension(format)}")
        file.parentFile?.mkdirs()
        val labels = exportLabels(context, passes.first())
        FileOutputStream(file).use { output ->
            if (format == PassExportFormat.PDF) {
                PassImageExporter.writePdf(output, passes, request, labels)
            } else {
                PassImageExporter.write(output, passes.single(), request, labels)
            }
        }
        return file
    }

    override fun shareExport(parts: Map<PassPart, PassUiModel>, request: PassExportRequest) {
        val uris = parts.map { (part, pass) ->
            // A part has its own pass id, so its folder is never the one of another part.
            val name = if (part == PassPart.Whole) pass.id else "${pass.id}/${context.partFileName(pass.description, part)}"
            FileProvider.getUriForFile(context, context.getString(R.string.authority_fileprovider), cacheExport(listOf(pass), request, name))
        }
        share(uris, PassImageExporter.mimeType(request.options.format))
    }

    override fun systemAccentColor(): Long? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.getColor(context, android.R.color.system_accent1_500).toLong() and 0xFFFFFFFFL
    } else {
        null
    }
}

@VisibleForTesting
internal fun createUrlIntent(url: String): Intent =
    Intent(Intent.ACTION_VIEW, url.toUri())

@VisibleForTesting
internal fun createLocationIntent(location: PlatformLocation): Intent =
    Intent(Intent.ACTION_VIEW, geoUri(location.address, location.latitude, location.longitude).toUri())

@VisibleForTesting
internal fun geoUri(address: String?, latitude: Double?, longitude: Double?): String {
    val query = java.net.URLEncoder.encode(
        address?.takeIf(String::isNotBlank) ?: listOfNotNull(latitude, longitude).joinToString(","),
        java.nio.charset.StandardCharsets.UTF_8.name(),
    ).replace("+", "%20")
    return if (latitude != null && longitude != null) {
        "geo:$latitude,$longitude?q=$query"
    } else {
        "geo:0,0?q=$query"
    }
}

@VisibleForTesting
fun createShareIntent(uris: List<Uri>, mimeType: String): Intent {
    if (uris.size == 1) return createShareIntent(uris.single(), mimeType)
    return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = mimeType
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        // The read access covers the URIs of the clip data.
        clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

@VisibleForTesting
fun createShareIntent(uri: Uri, mimeType: String) = Intent(Intent.ACTION_SEND).apply {
    type = mimeType
    putExtra(Intent.EXTRA_STREAM, uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
