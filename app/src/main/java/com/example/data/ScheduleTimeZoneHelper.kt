package com.example.data

import com.example.model.AnimeSchedule
import com.example.model.ScheduleDay
import com.example.model.ScheduleItem
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

data class ScheduleCountryOption(
    val zoneId: String,
    val countryName: String,
    val regionHint: String
)

data class ParsedScheduleCardTime(
    val targetDayKey: String,
    val formattedTime: String,
    val weekMinuteUtc: Int?,
    val hadExplicitSourceZone: Boolean
)

object ScheduleTimeZoneHelper {

    const val AUTO_ZONE_ID = ""
    private const val MINUTES_PER_DAY = 24 * 60
    private const val MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY

    val DAY_DEFS = listOf(
        "lunes" to "Lunes",
        "martes" to "Martes",
        "miercoles" to "Miércoles",
        "jueves" to "Jueves",
        "viernes" to "Viernes",
        "sabado" to "Sábado",
        "domingo" to "Domingo"
    )

    val COUNTRY_PRESETS: List<ScheduleCountryOption> = listOf(
        ScheduleCountryOption(AUTO_ZONE_ID, "Automático (tu país)", "Detecta la zona horaria del dispositivo"),
        ScheduleCountryOption("America/Mexico_City", "México", "Centro / CDMX"),
        ScheduleCountryOption("America/Tijuana", "México (Noroeste)", "Tijuana / Baja California"),
        ScheduleCountryOption("America/Bogota", "Colombia", "Bogotá"),
        ScheduleCountryOption("America/Lima", "Perú", "Lima"),
        ScheduleCountryOption("America/Guayaquil", "Ecuador", "Quito / Guayaquil"),
        ScheduleCountryOption("America/Panama", "Panamá", "Panamá"),
        ScheduleCountryOption("America/Santiago", "Chile", "Santiago"),
        ScheduleCountryOption("America/Argentina/Buenos_Aires", "Argentina", "Buenos Aires"),
        ScheduleCountryOption("America/Montevideo", "Uruguay", "Montevideo"),
        ScheduleCountryOption("America/Asuncion", "Paraguay", "Asunción"),
        ScheduleCountryOption("America/La_Paz", "Bolivia", "La Paz"),
        ScheduleCountryOption("America/Caracas", "Venezuela", "Caracas"),
        ScheduleCountryOption("America/Guatemala", "Guatemala", "Centroamérica"),
        ScheduleCountryOption("America/Costa_Rica", "Costa Rica", "San José"),
        ScheduleCountryOption("America/Santo_Domingo", "Rep. Dominicana", "Santo Domingo"),
        ScheduleCountryOption("Europe/Madrid", "España", "Madrid / Península"),
        ScheduleCountryOption("America/New_York", "Estados Unidos (Este)", "Nueva York / Miami"),
        ScheduleCountryOption("America/Los_Angeles", "Estados Unidos (Pacífico)", "Los Ángeles"),
        ScheduleCountryOption("Asia/Tokyo", "Japón", "Tokio (JST)")
    )

    private val TIME_TEXT_REGEX = Regex(
        """\b(\d{1,2}):(\d{2})(?:\s*(?:hrs?|h))?(?:\s*([ap])\.?\s*m\.?)?(?:\s*(UTC|GMT|JST|CST|CDT|EST|EDT|PST|PDT|CET|CEST|ART|CLT|CLST|PET|COT|VET|BOT|PYT|UYT)(?:\s*([+-]\d{1,2}(?::\d{2})?))?)?\b""",
        RegexOption.IGNORE_CASE
    )

    private val ISO_WITH_ZONE_REGEX = Regex(
        """^\d{4}-\d{2}-\d{2}[T\s]\d{2}:\d{2}(?::\d{2})?(?:\.\d+)?(Z|[+-]\d{2}:?\d{2})$""",
        RegexOption.IGNORE_CASE
    )

    private val NUMERIC_OFFSET_REGEX = Regex("""^(?:UTC|GMT)\s*([+-]\d{1,2})(?::?(\d{2}))?$""", RegexOption.IGNORE_CASE)

    fun resolveTargetTimeZone(preferredZoneId: String): TimeZone {
        val clean = preferredZoneId.trim()
        if (clean.isEmpty()) return TimeZone.getDefault()
        return TimeZone.getTimeZone(clean)
    }

    fun formatUtcOffset(timeZone: TimeZone, nowMillis: Long = System.currentTimeMillis()): String {
        val offsetMinutes = timeZone.getOffset(nowMillis) / 60_000
        if (offsetMinutes == 0) return "UTC+0"
        val sign = if (offsetMinutes >= 0) "+" else "-"
        val absMinutes = abs(offsetMinutes)
        val hours = absMinutes / 60
        val mins = absMinutes % 60
        return if (mins == 0) "UTC$sign$hours" else "UTC$sign$hours:${mins.toString().padStart(2, '0')}"
    }

    fun formatCountryTimezoneLabel(
        preferredZoneId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val clean = preferredZoneId.trim()
        val effectiveZone = resolveTargetTimeZone(clean)
        val offset = formatUtcOffset(effectiveZone, nowMillis)
        if (clean.isEmpty()) {
            val detectedCountry = resolveDetectedCountryName(effectiveZone)
            return if (detectedCountry.isNotBlank()) {
                "Tu país · $detectedCountry ($offset)"
            } else {
                "Tu país ($offset)"
            }
        }
        val preset = COUNTRY_PRESETS.firstOrNull { it.zoneId == clean }
        val label = preset?.countryName ?: resolveDetectedCountryName(effectiveZone).ifBlank {
            effectiveZone.id.substringAfterLast('/').replace('_', ' ')
        }
        return "$label ($offset)"
    }

    private fun resolveDetectedCountryName(timeZone: TimeZone): String {
        val preset = COUNTRY_PRESETS.firstOrNull { it.zoneId == timeZone.id }
        if (preset != null) return preset.countryName
        val localeCountry = Locale.getDefault().getDisplayCountry(Locale("es", "ES")).trim()
        if (localeCountry.isNotBlank()) return localeCountry
        return timeZone.id.substringAfterLast('/').replace('_', ' ')
    }

    fun dayKeyToIndex(dayKey: String): Int {
        val clean = dayKey.trim().lowercase(Locale.ROOT)
            .replace("á", "a")
            .replace("é", "e")
            .replace("í", "i")
            .replace("ó", "o")
            .replace("ú", "u")
        return DAY_DEFS.indexOfFirst { it.first == clean || clean.contains(it.first) }.coerceAtLeast(0)
    }

    fun indexToDayKey(index: Int): String = DAY_DEFS[index.mod(7)].first

    fun todayMondayFirstIndex(
        timeZone: TimeZone = TimeZone.getDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
    }

    fun todayDayKey(
        timeZone: TimeZone = TimeZone.getDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): String = indexToDayKey(todayMondayFirstIndex(timeZone, nowMillis))

    fun formatClock(hour24: Int, minute: Int, use24Hour: Boolean = true): String {
        val h = hour24.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return if (use24Hour) {
            "%02d:%02d".format(Locale.US, h, m)
        } else {
            val isPm = h >= 12
            val h12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            val suffix = if (isPm) "p. m." else "a. m."
            "$h12:${m.toString().padStart(2, '0')} $suffix"
        }
    }

    fun computeWeekMinuteUtc(
        dayKey: String,
        hour24: Int,
        minute: Int,
        sourceZone: TimeZone,
        nowMillis: Long = System.currentTimeMillis()
    ): Int? {
        val targetWeekday = when (dayKeyToIndex(dayKey)) {
            0 -> Calendar.MONDAY
            1 -> Calendar.TUESDAY
            2 -> Calendar.WEDNESDAY
            3 -> Calendar.THURSDAY
            4 -> Calendar.FRIDAY
            5 -> Calendar.SATURDAY
            6 -> Calendar.SUNDAY
            else -> return null
        }

        val cal = Calendar.getInstance(sourceZone).apply {
            timeInMillis = nowMillis
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, targetWeekday)
            set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = cal.timeInMillis
            firstDayOfWeek = Calendar.MONDAY
        }
        val utcDayIdx = calendarWeekdayToMondayIndex(utcCal.get(Calendar.DAY_OF_WEEK))
        val utcHour = utcCal.get(Calendar.HOUR_OF_DAY)
        val utcMin = utcCal.get(Calendar.MINUTE)
        return ((utcDayIdx * MINUTES_PER_DAY) + (utcHour * 60) + utcMin).mod(MINUTES_PER_WEEK)
    }

    fun projectWeekMinuteUtc(
        weekMinuteUtc: Int,
        targetZone: TimeZone,
        use24Hour: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<String, String> {
        val normalizedMin = weekMinuteUtc.mod(MINUTES_PER_WEEK)
        val utcDayIdx = normalizedMin / MINUTES_PER_DAY
        val minuteOfDay = normalizedMin % MINUTES_PER_DAY
        val utcHour = minuteOfDay / 60
        val utcMin = minuteOfDay % 60

        val utcWeekday = mondayIndexToCalendarWeekday(utcDayIdx)
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = nowMillis
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, utcWeekday)
            set(Calendar.HOUR_OF_DAY, utcHour)
            set(Calendar.MINUTE, utcMin)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val targetCal = Calendar.getInstance(targetZone).apply {
            timeInMillis = utcCal.timeInMillis
            firstDayOfWeek = Calendar.MONDAY
        }
        val targetDayIdx = calendarWeekdayToMondayIndex(targetCal.get(Calendar.DAY_OF_WEEK))
        val targetHour = targetCal.get(Calendar.HOUR_OF_DAY)
        val targetMin = targetCal.get(Calendar.MINUTE)
        return indexToDayKey(targetDayIdx) to formatClock(targetHour, targetMin, use24Hour)
    }

    fun epochMillisToScheduleTime(
        epochMillis: Long,
        targetZone: TimeZone,
        use24Hour: Boolean = true
    ): ParsedScheduleCardTime {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epochMillis
            firstDayOfWeek = Calendar.MONDAY
        }
        val utcDayIdx = calendarWeekdayToMondayIndex(utcCal.get(Calendar.DAY_OF_WEEK))
        val weekMinuteUtc = (utcDayIdx * MINUTES_PER_DAY) +
            (utcCal.get(Calendar.HOUR_OF_DAY) * 60) +
            utcCal.get(Calendar.MINUTE)

        val targetCal = Calendar.getInstance(targetZone).apply {
            timeInMillis = epochMillis
            firstDayOfWeek = Calendar.MONDAY
        }
        val targetDayKey = indexToDayKey(calendarWeekdayToMondayIndex(targetCal.get(Calendar.DAY_OF_WEEK)))
        val formatted = formatClock(
            targetCal.get(Calendar.HOUR_OF_DAY),
            targetCal.get(Calendar.MINUTE),
            use24Hour
        )
        return ParsedScheduleCardTime(
            targetDayKey = targetDayKey,
            formattedTime = formatted,
            weekMinuteUtc = weekMinuteUtc.mod(MINUTES_PER_WEEK),
            hadExplicitSourceZone = true
        )
    }

    fun convertScheduleToTimeZone(
        schedule: AnimeSchedule,
        targetZone: TimeZone,
        use24Hour: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): AnimeSchedule {
        val buckets = DAY_DEFS.associate { (key, _) -> key to mutableListOf<ScheduleItem>() }
        for (day in schedule.days) {
            for (item in day.items) {
                val weekMinute = item.weekMinuteUtc
                if (weekMinute != null) {
                    val (targetDayKey, formattedClock) = projectWeekMinuteUtc(
                        weekMinuteUtc = weekMinute,
                        targetZone = targetZone,
                        use24Hour = use24Hour,
                        nowMillis = nowMillis
                    )
                    val targetBucket = buckets[targetDayKey] ?: buckets[day.dayKey]
                    targetBucket?.add(item.copy(releaseTime = formattedClock))
                } else {
                    buckets[day.dayKey]?.add(item)
                }
            }
        }
        val newDays = DAY_DEFS.map { (dayKey, dayLabel) ->
            val sortedItems = buckets[dayKey].orEmpty()
                .distinctBy { it.slug }
                .sortedWith(
                    compareBy<ScheduleItem> { item ->
                        parseHourMinuteSortKey(item.releaseTime) ?: Int.MAX_VALUE
                    }
                )
            ScheduleDay(dayKey = dayKey, dayLabel = dayLabel, items = sortedItems)
        }
        return schedule.copy(days = newDays)
    }

    fun hasJsTimeZoneConversionScript(html: String): Boolean {
        if (html.isBlank()) return false
        val lower = html.lowercase(Locale.ROOT)
        return lower.contains("intl.datetimeformat") ||
            lower.contains("gettimezoneoffset") ||
            lower.contains("tolocaletimestring") ||
            lower.contains("resolvedoptions().timezone") ||
            lower.contains("data-day-list") && lower.contains("<script")
    }

    fun detectPageSourceTimeZone(html: String): TimeZone? {
        if (html.isBlank()) return null
        val explicitIana = Regex(
            """(?:data-(?:timezone|tz|base-tz)\s*=\s*["']|timezone\s*[:=]\s*["'])(Asia/Tokyo|UTC|Etc/UTC|GMT|America/[A-Za-z_]+(?:/[A-Za-z_]+)?|Europe/[A-Za-z_]+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)
        if (!explicitIana.isNullOrBlank()) {
            return TimeZone.getTimeZone(explicitIana)
        }

        val lower = html.lowercase(Locale.ROOT)
        return when {
            Regex("""(?:horario|zona\s*horaria|hora\s*base)[^<\n]{0,60}(?:jap[oó]n|jst|tokyo|utc\s*\+\s*9|gmt\s*\+\s*9)""").containsMatchIn(lower) ->
                TimeZone.getTimeZone("Asia/Tokyo")
            Regex("""(?:horario|zona\s*horaria|hora\s*base)[^<\n]{0,60}(?:m[eé]xico|cdmx|cst|utc\s*-\s*6|gmt\s*-\s*6)""").containsMatchIn(lower) ->
                TimeZone.getTimeZone("America/Mexico_City")
            Regex("""(?:horario|zona\s*horaria|hora\s*base)[^<\n]{0,60}(?:utc|gmt\s*\+?0)""").containsMatchIn(lower) ->
                TimeZone.getTimeZone("UTC")
            else -> null
        }
    }

    fun parseCardTime(
        node: Element,
        sourceDayKey: String,
        assumeTimeZone: TimeZone? = null,
        pageSourceZone: TimeZone? = null,
        targetTimeZone: TimeZone = TimeZone.getDefault(),
        use24Hour: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): ParsedScheduleCardTime {
        // 1. Check epoch timestamps on the card or time elements
        val epochAttrs = listOf("data-timestamp", "data-epoch", "data-ts", "data-unix", "data-utc-ts")
        val timeElement = node.selectFirst("time[datetime], [data-timestamp], [data-epoch], [data-utc], [data-iso], [data-datetime], [data-time], [data-hora], [data-hour], [data-jst]")
        val candidateNodes = listOfNotNull(node, timeElement)

        for (el in candidateNodes) {
            for (attr in epochAttrs) {
                val raw = el.attr(attr).trim()
                val num = raw.toLongOrNull()
                if (num != null && num > 1_000_000_000L) {
                    val millis = if (num < 10_000_000_000L) num * 1000L else num
                    return epochMillisToScheduleTime(millis, targetTimeZone, use24Hour)
                }
            }
            val rawDataTime = el.attr("data-time").trim()
            if (rawDataTime.matches(Regex("""^\d{10,13}$"""))) {
                val num = rawDataTime.toLongOrNull()
                if (num != null && num > 1_000_000_000L) {
                    val millis = if (num < 10_000_000_000L) num * 1000L else num
                    return epochMillisToScheduleTime(millis, targetTimeZone, use24Hour)
                }
            }
        }

        // 2. Check ISO-8601 datetime strings with Z or ±HH:MM
        val isoAttrs = listOf("datetime", "data-iso", "data-datetime", "data-utc", "data-date", "data-time")
        for (el in candidateNodes) {
            for (attr in isoAttrs) {
                val raw = el.attr(attr).trim()
                if (ISO_WITH_ZONE_REGEX.matches(raw)) {
                    parseIsoInstantMillis(raw)?.let { millis ->
                        return epochMillisToScheduleTime(millis, targetTimeZone, use24Hour)
                    }
                }
            }
        }

        // 3. Extract HH:mm / h:mm AM/PM + optional zone token from attributes or card text
        val attrTimeCandidate = candidateNodes.firstNotNullOfOrNull { el ->
            listOf(
                el.attr("data-jst").takeIf { it.isNotBlank() }?.let { "$it JST" },
                el.attr("data-utc").takeIf { it.isNotBlank() }?.let { "$it UTC" },
                el.attr("data-time").takeIf { it.isNotBlank() },
                el.attr("data-hora").takeIf { it.isNotBlank() },
                el.attr("data-hour").takeIf { it.isNotBlank() }
            ).firstOrNull()
        }
        val textMatch = attrTimeCandidate?.let { TIME_TEXT_REGEX.find(it) }
            ?: TIME_TEXT_REGEX.find(node.text())

        if (textMatch == null) {
            return ParsedScheduleCardTime(
                targetDayKey = sourceDayKey,
                formattedTime = "",
                weekMinuteUtc = null,
                hadExplicitSourceZone = false
            )
        }

        val hourRaw = textMatch.groupValues[1].toIntOrNull()
        val minute = textMatch.groupValues[2].toIntOrNull()
        val amPm = textMatch.groupValues[3].lowercase(Locale.ROOT)
        val zoneToken = textMatch.groupValues[4].trim()
        val zoneOffsetToken = textMatch.groupValues[5].trim()

        if (hourRaw == null || minute == null || minute !in 0..59) {
            return ParsedScheduleCardTime(
                targetDayKey = sourceDayKey,
                formattedTime = "",
                weekMinuteUtc = null,
                hadExplicitSourceZone = false
            )
        }

        val hour24 = when {
            amPm == "a" && hourRaw in 1..12 -> if (hourRaw == 12) 0 else hourRaw
            amPm == "p" && hourRaw in 1..12 -> if (hourRaw == 12) 12 else hourRaw + 12
            hourRaw in 0..23 -> hourRaw
            else -> return ParsedScheduleCardTime(
                targetDayKey = sourceDayKey,
                formattedTime = "",
                weekMinuteUtc = null,
                hadExplicitSourceZone = false
            )
        }

        val cardAttrZone = candidateNodes.firstNotNullOfOrNull { el ->
            listOf(el.attr("data-timezone"), el.attr("data-tz"))
                .firstOrNull { it.isNotBlank() }
                ?.let { resolveZoneFromTokenOrId(it) }
        }
        val textTokenZone = if (zoneToken.isNotBlank()) {
            resolveZoneFromTokenOrId(if (zoneOffsetToken.isNotBlank()) "$zoneToken$zoneOffsetToken" else zoneToken)
        } else {
            null
        }

        val explicitZone = cardAttrZone ?: textTokenZone ?: assumeTimeZone ?: pageSourceZone
        val hadExplicit = cardAttrZone != null || textTokenZone != null || pageSourceZone != null

        if (explicitZone == null) {
            // Preserve bare time string when no source timezone metadata exists (keeps static HTML / unit tests intact)
            val weekMin = computeWeekMinuteUtc(
                dayKey = sourceDayKey,
                hour24 = hour24,
                minute = minute,
                sourceZone = targetTimeZone,
                nowMillis = nowMillis
            )
            return ParsedScheduleCardTime(
                targetDayKey = sourceDayKey,
                formattedTime = formatClock(hour24, minute, use24Hour),
                weekMinuteUtc = weekMin,
                hadExplicitSourceZone = false
            )
        }

        val weekMinUtc = computeWeekMinuteUtc(
            dayKey = sourceDayKey,
            hour24 = hour24,
            minute = minute,
            sourceZone = explicitZone,
            nowMillis = nowMillis
        )
        if (weekMinUtc == null) {
            return ParsedScheduleCardTime(
                targetDayKey = sourceDayKey,
                formattedTime = formatClock(hour24, minute, use24Hour),
                weekMinuteUtc = null,
                hadExplicitSourceZone = hadExplicit
            )
        }
        val (targetDay, formattedLocal) = projectWeekMinuteUtc(
            weekMinuteUtc = weekMinUtc,
            targetZone = targetTimeZone,
            use24Hour = use24Hour,
            nowMillis = nowMillis
        )
        return ParsedScheduleCardTime(
            targetDayKey = targetDay,
            formattedTime = formattedLocal,
            weekMinuteUtc = weekMinUtc,
            hadExplicitSourceZone = hadExplicit
        )
    }

    private fun resolveZoneFromTokenOrId(token: String): TimeZone? {
        val clean = token.trim()
        if (clean.isEmpty()) return null
        val numeric = NUMERIC_OFFSET_REGEX.find(clean)
        if (numeric != null) {
            val hours = numeric.groupValues[1].toIntOrNull() ?: return null
            val mins = numeric.groupValues[2].toIntOrNull() ?: 0
            val sign = if (hours >= 0) "+" else "-"
            val absH = abs(hours).toString().padStart(2, '0')
            val absM = mins.toString().padStart(2, '0')
            return TimeZone.getTimeZone("GMT$sign$absH:$absM")
        }
        return when (clean.uppercase(Locale.ROOT)) {
            "JST" -> TimeZone.getTimeZone("Asia/Tokyo")
            "UTC", "GMT", "Z" -> TimeZone.getTimeZone("UTC")
            "CST", "CDT" -> TimeZone.getTimeZone("America/Mexico_City")
            "EST", "EDT" -> TimeZone.getTimeZone("America/New_York")
            "PST", "PDT" -> TimeZone.getTimeZone("America/Los_Angeles")
            "CET", "CEST" -> TimeZone.getTimeZone("Europe/Madrid")
            "ART" -> TimeZone.getTimeZone("America/Argentina/Buenos_Aires")
            "CLT", "CLST" -> TimeZone.getTimeZone("America/Santiago")
            "PET" -> TimeZone.getTimeZone("America/Lima")
            "COT" -> TimeZone.getTimeZone("America/Bogota")
            "VET" -> TimeZone.getTimeZone("America/Caracas")
            "BOT" -> TimeZone.getTimeZone("America/La_Paz")
            "PYT" -> TimeZone.getTimeZone("America/Asuncion")
            "UYT" -> TimeZone.getTimeZone("America/Montevideo")
            else -> TimeZone.getTimeZone(clean)
        }
    }

    private fun parseIsoInstantMillis(rawIso: String): Long? {
        val normalized = rawIso.trim().replace(' ', 'T')
            .replace(Regex("""([+-]\d{2}):(\d{2})$"""), "$1$2")
            .replace(Regex("""\.\d+"""), "")
            .let { if (it.endsWith("Z", ignoreCase = true)) it.dropLast(1) + "+0000" else it }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mmZ"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(normalized)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun parseHourMinuteSortKey(rawClock: String): Int? {
        val match = TIME_TEXT_REGEX.find(rawClock.trim()) ?: return null
        val hRaw = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        val amPm = match.groupValues[3].lowercase(Locale.ROOT)
        val h24 = when {
            amPm == "a" && hRaw in 1..12 -> if (hRaw == 12) 0 else hRaw
            amPm == "p" && hRaw in 1..12 -> if (hRaw == 12) 12 else hRaw + 12
            hRaw in 0..23 -> hRaw
            else -> return null
        }
        return h24 * 60 + m
    }

    private fun calendarWeekdayToMondayIndex(dayOfWeek: Int): Int = when (dayOfWeek) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> 0
    }

    private fun mondayIndexToCalendarWeekday(index: Int): Int = when (index.mod(7)) {
        0 -> Calendar.MONDAY
        1 -> Calendar.TUESDAY
        2 -> Calendar.WEDNESDAY
        3 -> Calendar.THURSDAY
        4 -> Calendar.FRIDAY
        5 -> Calendar.SATURDAY
        6 -> Calendar.SUNDAY
        else -> Calendar.MONDAY
    }
}
