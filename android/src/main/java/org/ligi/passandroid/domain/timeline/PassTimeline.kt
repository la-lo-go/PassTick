package org.ligi.passandroid.domain.timeline

import org.ligi.passandroid.repository.PassSnapshot
import org.threeten.bp.Duration
import org.threeten.bp.Instant
import org.threeten.bp.LocalDate
import org.threeten.bp.ZoneId
import org.threeten.bp.ZonedDateTime

private val DefaultEventDuration: Duration = Duration.ofHours(2)

enum class EventTemporalState {
    TODAY,
    UPCOMING,
    PAST,
}

data class PassDeepLinkData(val passId: String) {
    init {
        require(passId.isNotBlank()) { "Pass id must not be blank" }
    }
}

data class PassEvent(
    val id: String,
    val pass: PassDeepLinkData,
    val title: String,
    val startsAt: Instant,
    val endsAt: Instant,
    val location: String?,
    val temporalState: EventTemporalState,
    /** The zone of the pass. Home and the ticket show the times in this zone. */
    val zoneId: ZoneId,
    /** True when the pass has no start. Then [startsAt] is only an estimate for reminders. */
    val isEndOnly: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val hasBarcode: Boolean = false,
    val isProtected: Boolean = false,
    val expiresAt: Instant? = null,
) {
    /** The time that the pass itself gives: its start, or its end when it has no start. */
    val shownAt: ZonedDateTime get() = (if (isEndOnly) endsAt else startsAt).atZone(zoneId)
}

/**
 * A pass expires when its validity end is in the past. The exact end instant is not expired yet.
 */
fun PassEvent.isExpired(now: Instant): Boolean = expiresAt?.isBefore(now) == true

data class NormalizedPassTimeSpan(val startsAt: Instant, val endsAt: Instant)

fun PassSnapshot.normalizedTimeSpan(): NormalizedPassTimeSpan? {
    val span = calendarTimeSpan ?: return null
    val start = span.from ?: span.to?.minus(DefaultEventDuration) ?: return null
    val rawEnd = span.to ?: start.plus(DefaultEventDuration)
    val end = if (rawEnd.isBefore(start)) start else rawEnd
    return NormalizedPassTimeSpan(start.toInstant(), end.toInstant())
}

data class TimelineDay(
    val date: LocalDate,
    val events: List<PassEvent>,
)

data class PassTimeline(
    val zoneId: ZoneId,
    val days: List<TimelineDay>,
    val nearestEventId: String?,
) {
    companion object {
        fun empty(zoneId: ZoneId = ZoneId.systemDefault()) = PassTimeline(zoneId, emptyList(), null)
    }
}

fun buildPassTimeline(
    passes: List<PassSnapshot>,
    now: Instant,
    zoneId: ZoneId,
): PassTimeline {
    val events = passes.mapNotNull { pass -> pass.toEvent(now) }
        .sortedWith(compareBy({ it.shownAt.toInstant() }, PassEvent::endsAt, PassEvent::id))

    // Two zones can put a later event on an earlier date, so the dates need their own order.
    val days = events
        .groupBy { it.shownAt.toLocalDate() }
        .toSortedMap()
        .map { (date, dayEvents) -> TimelineDay(date, dayEvents.toList()) }

    return PassTimeline(
        zoneId = zoneId,
        days = days,
        nearestEventId = events.firstOrNull { event ->
            event.endsAt.isAfter(now) || !event.startsAt.isBefore(now)
        }?.id,
    )
}

private fun PassSnapshot.toEvent(now: Instant): PassEvent? {
    val span = normalizedTimeSpan() ?: return null
    val from = calendarTimeSpan?.from
    val shownDate = from ?: calendarTimeSpan?.to ?: return null
    val today = now.atZone(shownDate.zone).toLocalDate()
    val eventLocation = locations.firstOrNull { !it.name.isNullOrBlank() } ?: locations.firstOrNull()
    // The start date defines the day of an event, in the zone of the pass as on Home.
    val temporalState = when {
        shownDate.toLocalDate().isBefore(today) -> EventTemporalState.PAST
        shownDate.toLocalDate().isAfter(today) -> EventTemporalState.UPCOMING
        else -> EventTemporalState.TODAY
    }

    return PassEvent(
        id = "pass:$id:event",
        pass = PassDeepLinkData(id),
        title = description,
        startsAt = span.startsAt,
        endsAt = span.endsAt,
        location = eventLocation?.name?.takeIf(String::isNotBlank),
        temporalState = temporalState,
        zoneId = shownDate.zone,
        isEndOnly = from == null,
        latitude = eventLocation?.latitude,
        longitude = eventLocation?.longitude,
        hasBarcode = barcodeFormat != null && !barcodeMessage.isNullOrBlank(),
        isProtected = isProtected,
        expiresAt = expiresAt?.toInstant(),
    )
}

private fun Instant.atZone(zoneId: ZoneId): ZonedDateTime = ZonedDateTime.ofInstant(this, zoneId)
