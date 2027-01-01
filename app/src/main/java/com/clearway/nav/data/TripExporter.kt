package com.clearway.nav.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.TripSpeedColorScale
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Exports [RecordedTrip] journeys to valid GPX 1.1 XML, RFC-4180 CSV, and styled
 * native Android A4 PDF reports with speed-colored route maps & speed profile charts.
 */
object TripExporter {
    private const val MPS_TO_MPH = 2.23693629f
    private const val MPS_TO_KMH = 3.6f
    private const val A4_WIDTH = 595
    private const val A4_HEIGHT = 842

    private val isoUtcFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)
    private val localDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK)
    private val localTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
    private val fileStampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd_HHmm").withZone(ZoneOffset.UTC)

    /**
     * Pure-JVM GPX 1.1 XML exporter with UTC `<time>`, Start/End/Pause `<wpt>` waypoints,
     * and speed/limit/road `<extensions>` on every `<trkpt>`.
     */
    fun exportToGpxString(trip: RecordedTrip): String = buildString {
        val tripTitle = "${trip.startLabel} to ${trip.endLabel}"
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<gpx version="1.1" creator="Clearway" xmlns="http://www.topografix.com/GPX/1/1">""")
        appendLine("  <metadata>")
        appendLine("    <name>${xmlEscape(tripTitle)}</name>")
        appendLine("    <time>${isoUtc(trip.startTimeMs)}</time>")
        appendLine("  </metadata>")

        // Start & End waypoints
        appendLine("""  <wpt lat="${fmtCoord(trip.startLocation.lat)}" lon="${fmtCoord(trip.startLocation.lon)}">""")
        appendLine("    <time>${isoUtc(trip.startTimeMs)}</time>")
        appendLine("    <name>Start: ${xmlEscape(trip.startLabel)}</name>")
        appendLine("  </wpt>")
        appendLine("""  <wpt lat="${fmtCoord(trip.endLocation.lat)}" lon="${fmtCoord(trip.endLocation.lon)}">""")
        appendLine("    <time>${isoUtc(trip.endTimeMs)}</time>")
        appendLine("    <name>End: ${xmlEscape(trip.endLabel)}</name>")
        appendLine("  </wpt>")

        // Long pause waypoints
        for (pause in trip.pauses) {
            appendLine("""  <wpt lat="${fmtCoord(pause.location.lat)}" lon="${fmtCoord(pause.location.lon)}">""")
            appendLine("    <time>${isoUtc(pause.startTimeMs)}</time>")
            appendLine("    <name>Pause (${pause.durationSeconds}s): ${xmlEscape(pause.roadName)}</name>")
            appendLine("    <desc>Stopped from ${isoUtc(pause.startTimeMs)} to ${isoUtc(pause.endTimeMs)}</desc>")
            appendLine("  </wpt>")
        }

        appendLine("  <trk>")
        appendLine("    <name>${xmlEscape(tripTitle)}</name>")
        appendLine("    <trkseg>")
        for (pt in trip.points) {
            val mph = String.format(Locale.US, "%.1f", pt.speedMps * MPS_TO_MPH)
            val mps = String.format(Locale.US, "%.2f", pt.speedMps)
            appendLine("""      <trkpt lat="${fmtCoord(pt.lat)}" lon="${fmtCoord(pt.lon)}">""")
            appendLine("        <time>${isoUtc(pt.timestampMs)}</time>")
            appendLine("        <extensions>")
            appendLine("          <speed_mps>$mps</speed_mps>")
            appendLine("          <speed_mph>$mph</speed_mph>")
            appendLine("          <speed_limit_mph>${pt.speedLimitMph}</speed_limit_mph>")
            appendLine("          <road>${xmlEscape(pt.roadName)}</road>")
            appendLine("        </extensions>")
            appendLine("      </trkpt>")
        }
        appendLine("    </trkseg>")
        appendLine("  </trk>")
        appendLine("</gpx>")
    }

    /**
     * Pure-JVM CSV exporter with header:
     * `timestamp_iso,lat,lon,speed_mph,speed_kmh,speed_limit_mph,road_name`
     */
    fun exportToCsvString(trip: RecordedTrip): String = buildString {
        appendLine("timestamp_iso,lat,lon,speed_mph,speed_kmh,speed_limit_mph,road_name")
        for (pt in trip.points) {
            val mph = String.format(Locale.US, "%.1f", pt.speedMps * MPS_TO_MPH)
            val kmh = String.format(Locale.US, "%.1f", pt.speedMps * MPS_TO_KMH)
            append(isoUtc(pt.timestampMs)).append(',')
            append(fmtCoord(pt.lat)).append(',')
            append(fmtCoord(pt.lon)).append(',')
            append(mph).append(',')
            append(kmh).append(',')
            append(pt.speedLimitMph).append(',')
            appendLine(csvEscape(pt.roadName))
        }
    }

    /** Writes GPX file to `cacheDir/exports/` for sharing via `FileProvider`. */
    fun writeGpxFile(context: Context, trip: RecordedTrip): File {
        val file = File(exportsDir(context), "clearway_trip_${fileStamp(trip.startTimeMs)}.gpx")
        file.writeText(exportToGpxString(trip), Charsets.UTF_8)
        return file
    }

    /** Writes CSV file to `cacheDir/exports/` for sharing via `FileProvider`. */
    fun writeCsvFile(context: Context, trip: RecordedTrip): File {
        val file = File(exportsDir(context), "clearway_trip_${fileStamp(trip.startTimeMs)}.csv")
        file.writeText(exportToCsvString(trip), Charsets.UTF_8)
        return file
    }

    /**
     * Renders a crisp styled A4 PDF Trip Report to `cacheDir/exports/` using native `PdfDocument`.
     */
    fun writePdfFile(context: Context, trip: RecordedTrip, unit: DistanceUnit): File {
        val file = File(exportsDir(context), "clearway_trip_${fileStamp(trip.startTimeMs)}.pdf")
        val doc = PdfDocument()
        val zone = ZoneId.systemDefault()
        val dateStr = Instant.ofEpochMilli(trip.startTimeMs).atZone(zone).format(localDateFormatter)
        val startClock = Instant.ofEpochMilli(trip.startTimeMs).atZone(zone).format(localTimeFormatter)
        val endClock = Instant.ofEpochMilli(trip.endTimeMs).atZone(zone).format(localTimeFormatter)

        val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas
        val margin = 32f
        val contentWidth = A4_WIDTH - margin * 2f

        val bgPaint = Paint().apply { color = Color.WHITE }
        canvas.drawRect(0f, 0f, A4_WIDTH.toFloat(), A4_HEIGHT.toFloat(), bgPaint)

        // 1. Header bar
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111315") }
        canvas.drawRoundRect(RectF(margin, 24f, A4_WIDTH - margin, 94f), 10f, 10f, headerPaint)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText("Clearway Trip Report", margin + 16f, 52f, titlePaint)
        canvas.drawText("$dateStr · $startClock → $endClock", margin + 16f, 69f, subPaint)
        canvas.drawText("${trip.startLabel}  →  ${trip.endLabel}", margin + 16f, 84f, subPaint)

        // 2. KPI Cards row
        val speedUnit = DistanceFormatter.speedUnitLabel(unit)
        val kpis = listOf(
            "Distance" to DistanceFormatter.formatDistance(trip.totalDistanceMeters, unit),
            "Total Time" to formatDurationShort(trip.totalDurationSeconds),
            "Moving Time" to formatDurationShort(trip.movingDurationSeconds),
            "Pause Time" to formatDurationShort(trip.pauseDurationSeconds),
            "Trip Avg" to "${DistanceFormatter.formatSpeed(trip.averageSpeedMps, unit)} $speedUnit",
            "Moving Avg" to "${DistanceFormatter.formatSpeed(trip.movingAverageSpeedMps, unit)} $speedUnit",
            "Max Speed" to "${DistanceFormatter.formatSpeed(trip.maxSpeedMps, unit)} $speedUnit"
        )
        drawKpiRow(canvas, margin, 106f, contentWidth, kpis)

        // 3. Speed-colored vector route map + 10-mph legend
        val mapRect = RectF(margin, 166f, A4_WIDTH - margin, 366f)
        drawSpeedRouteMap(canvas, mapRect, trip)
        drawSpeedLegend(canvas, margin, 374f, contentWidth, unit)

        // 4. Speed-over-time profile chart
        val chartRect = RectF(margin, 412f, A4_WIDTH - margin, 528f)
        drawSpeedProfileChart(canvas, chartRect, trip, unit)

        // 5. Route Legs table
        var y = drawLegsTable(canvas, margin, 548f, contentWidth, trip, unit)

        // 6. Long Pauses table (if space or fits below)
        if (trip.pauses.isNotEmpty() && y < A4_HEIGHT - 90f) {
            drawPausesTable(canvas, margin, y + 14f, contentWidth, trip, zone)
        }

        doc.finishPage(page)
        FileOutputStream(file).use { out -> doc.writeTo(out) }
        doc.close()
        return file
    }

    private fun drawKpiRow(
        canvas: Canvas,
        x: Float,
        y: Float,
        totalWidth: Float,
        kpis: List<Pair<String, String>>
    ) {
        val gap = 6f
        val cardWidth = (totalWidth - gap * (kpis.size - 1)) / kpis.size
        val cardHeight = 48f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5F9") }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 7.5f
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        kpis.forEachIndexed { idx, (label, value) ->
            val left = x + idx * (cardWidth + gap)
            canvas.drawRoundRect(RectF(left, y, left + cardWidth, y + cardHeight), 6f, 6f, bg)
            canvas.drawText(label, left + 7f, y + 17f, labelPaint)
            canvas.drawText(value, left + 7f, y + 36f, valPaint)
        }
    }

    private fun drawSpeedRouteMap(canvas: Canvas, rect: RectF, trip: RecordedTrip) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#141517") }
        canvas.drawRoundRect(rect, 10f, 10f, bg)

        if (trip.points.size < 2) return
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        for (p in trip.points) {
            minLat = min(minLat, p.lat)
            maxLat = max(maxLat, p.lat)
            minLon = min(minLon, p.lon)
            maxLon = max(maxLon, p.lon)
        }
        val latSpan = max(0.0005, maxLat - minLat)
        val lonSpan = max(0.0005, maxLon - minLon)
        val pad = 22f
        val drawW = rect.width() - pad * 2f
        val drawH = rect.height() - pad * 2f
        val cosLat = kotlin.math.cos(Math.toRadians((minLat + maxLat) * 0.5)).coerceAtLeast(0.2)
        val scaledLonSpan = lonSpan * cosLat
        val scale = min(drawW / scaledLonSpan.toFloat(), drawH / latSpan.toFloat())
        val offsetX = rect.left + pad + (drawW - (scaledLonSpan * scale).toFloat()) * 0.5f
        val offsetY = rect.top + pad + (drawH - (latSpan * scale).toFloat()) * 0.5f

        fun toX(lon: Double): Float = offsetX + ((lon - minLon) * cosLat * scale).toFloat()
        fun toY(lat: Double): Float = offsetY + ((maxLat - lat) * scale).toFloat()

        // Draw subtle casing first
        val casingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B0C0E")
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val casingPath = Path().apply {
            moveTo(toX(trip.points[0].lon), toY(trip.points[0].lat))
            for (i in 1 until trip.points.size) {
                lineTo(toX(trip.points[i].lon), toY(trip.points[i].lat))
            }
        }
        canvas.drawPath(casingPath, casingPaint)

        // Draw speed-colored segments
        val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until trip.points.lastIndex) {
            val a = trip.points[i]
            val b = trip.points[i + 1]
            val avgMps = (a.speedMps + b.speedMps) * 0.5f
            val bracket = TripSpeedColorScale.bracketForSpeedMps(avgMps)
            segPaint.color = bracket.argbInt
            segPaint.strokeWidth = (bracket.lineWidth * 0.65f).coerceIn(2.6f, 5.4f)
            canvas.drawLine(toX(a.lon), toY(a.lat), toX(b.lon), toY(b.lat), segPaint)
        }

        // Draw Pause markers
        val pausePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
        for (pause in trip.pauses) {
            canvas.drawCircle(toX(pause.location.lon), toY(pause.location.lat), 5f, pausePaint)
        }

        // Start & End markers
        val whiteBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val startPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10B981") }
        val endPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111316") }
        val sx = toX(trip.startLocation.lon)
        val sy = toY(trip.startLocation.lat)
        val ex = toX(trip.endLocation.lon)
        val ey = toY(trip.endLocation.lat)
        canvas.drawCircle(sx, sy, 7.5f, whiteBorder)
        canvas.drawCircle(sx, sy, 5.5f, startPaint)
        canvas.drawCircle(ex, ey, 7.5f, whiteBorder)
        canvas.drawCircle(ex, ey, 5.5f, endPaint)
    }

    private fun drawSpeedLegend(canvas: Canvas, x: Float, y: Float, totalWidth: Float, unit: DistanceUnit) {
        val brackets = TripSpeedColorScale.ALL_BRACKETS
        val segW = totalWidth / brackets.size
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 7.5f
            textAlign = Paint.Align.CENTER
        }
        val suffix = if (unit == DistanceUnit.METRIC) "km/h" else "mph"
        brackets.forEachIndexed { i, b ->
            barPaint.color = b.argbInt
            val left = x + i * segW
            canvas.drawRect(left, y, left + segW - 1.5f, y + 9f, barPaint)
            val txt = if (unit == DistanceUnit.METRIC) {
                val minK = ((b.minMph * 1.60934f) / 10f).toInt() * 10
                val maxK = b.maxMphExclusive?.let { ((it * 1.60934f) / 10f).toInt() * 10 }
                if (maxK == null) "$minK+" else "$minK–$maxK"
            } else {
                b.label
            }
            canvas.drawText(if (i == brackets.lastIndex) "$txt $suffix" else txt, left + segW * 0.5f, y + 20f, labelPaint)
        }
    }

    private fun drawSpeedProfileChart(canvas: Canvas, rect: RectF, trip: RecordedTrip, unit: DistanceUnit) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F8FAFC") }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 8f, 8f, bg)
        canvas.drawRoundRect(rect, 8f, 8f, border)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("Speed Profile (${DistanceFormatter.speedUnitLabel(unit)})", rect.left + 12f, rect.top + 16f, titlePaint)
        if (trip.points.size < 2) return

        val plotLeft = rect.left + 32f
        val plotRight = rect.right - 12f
        val plotTop = rect.top + 26f
        val plotBottom = rect.bottom - 16f
        val plotW = plotRight - plotLeft
        val plotH = plotBottom - plotTop

        val factor = if (unit == DistanceUnit.METRIC) MPS_TO_KMH else MPS_TO_MPH
        val maxDataSpeed = trip.points.maxOfOrNull { it.speedMps * factor } ?: 40f
        val maxLimit = trip.points.maxOfOrNull {
            if (unit == DistanceUnit.METRIC) it.speedLimitMph * 1.60934f else it.speedLimitMph.toFloat()
        } ?: 0f
        val yMax = max(30f, max(maxDataSpeed, maxLimit) * 1.15f)
        val tStart = trip.points.first().timestampMs
        val tSpan = max(1L, trip.points.last().timestampMs - tStart).toFloat()

        // Dashed speed-limit reference line
        val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EF4444")
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
        }
        val limitPath = Path()
        var startedLimit = false
        for (p in trip.points) {
            if (p.speedLimitMph <= 0) {
                startedLimit = false
                continue
            }
            val lx = plotLeft + ((p.timestampMs - tStart) / tSpan) * plotW
            val lVal = if (unit == DistanceUnit.METRIC) p.speedLimitMph * 1.60934f else p.speedLimitMph.toFloat()
            val ly = plotBottom - (lVal / yMax) * plotH
            if (!startedLimit) {
                limitPath.moveTo(lx, ly)
                startedLimit = true
            } else {
                limitPath.lineTo(lx, ly)
            }
        }
        canvas.drawPath(limitPath, limitPaint)

        // Speed polyline
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B6CE5")
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeJoin = Paint.Join.ROUND
        }
        val speedPath = Path()
        trip.points.forEachIndexed { i, p ->
            val sx = plotLeft + ((p.timestampMs - tStart) / tSpan) * plotW
            val sy = plotBottom - ((p.speedMps * factor) / yMax) * plotH
            if (i == 0) speedPath.moveTo(sx, sy) else speedPath.lineTo(sx, sy)
        }
        canvas.drawPath(speedPath, linePaint)

        val axisLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 7.5f
        }
        canvas.drawText("${yMax.toInt()}", rect.left + 8f, plotTop + 6f, axisLabel)
        canvas.drawText("0", rect.left + 16f, plotBottom, axisLabel)
    }

    private fun drawLegsTable(
        canvas: Canvas,
        x: Float,
        startY: Float,
        width: Float,
        trip: RecordedTrip,
        unit: DistanceUnit
    ): Float {
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val hdrBg = Paint().apply { color = Color.parseColor("#E2E8F0") }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 8.2f
        }
        val speedUnit = DistanceFormatter.speedUnitLabel(unit)
        var y = startY
        canvas.drawText("Route Legs (${trip.legs.size})", x, y, headingPaint)
        y += 8f
        canvas.drawRect(x, y, x + width, y + 16f, hdrBg)
        canvas.drawText("Road", x + 6f, y + 11f, textPaint)
        canvas.drawText("Limit", x + width * 0.44f, y + 11f, textPaint)
        canvas.drawText("Distance", x + width * 0.58f, y + 11f, textPaint)
        canvas.drawText("Avg", x + width * 0.74f, y + 11f, textPaint)
        canvas.drawText("Max", x + width * 0.87f, y + 11f, textPaint)
        y += 16f

        val maxRows = if (trip.pauses.isNotEmpty()) 9 else 14
        for (leg in trip.legs.take(maxRows)) {
            if (y > A4_HEIGHT - 36f) break
            val road = if (leg.roadName.length > 28) leg.roadName.take(27) + "…" else leg.roadName
            val limitTxt = if (leg.speedLimitMph > 0) "${leg.speedLimitMph} mph" else "—"
            canvas.drawText(road, x + 6f, y + 11f, textPaint)
            canvas.drawText(limitTxt, x + width * 0.44f, y + 11f, textPaint)
            canvas.drawText(DistanceFormatter.formatDistance(leg.distanceMeters, unit), x + width * 0.58f, y + 11f, textPaint)
            canvas.drawText("${DistanceFormatter.formatSpeed(leg.averageSpeedMps, unit)} $speedUnit", x + width * 0.74f, y + 11f, textPaint)
            canvas.drawText("${DistanceFormatter.formatSpeed(leg.maxSpeedMps, unit)} $speedUnit", x + width * 0.87f, y + 11f, textPaint)
            y += 14f
        }
        return y
    }

    private fun drawPausesTable(
        canvas: Canvas,
        x: Float,
        startY: Float,
        width: Float,
        trip: RecordedTrip,
        zone: ZoneId
    ) {
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val hdrBg = Paint().apply { color = Color.parseColor("#FEF3C7") }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 8.2f
        }
        var y = startY
        canvas.drawText("Long Pauses (${trip.pauses.size})", x, y, headingPaint)
        y += 8f
        canvas.drawRect(x, y, x + width, y + 16f, hdrBg)
        canvas.drawText("Time Window", x + 6f, y + 11f, textPaint)
        canvas.drawText("Duration", x + width * 0.30f, y + 11f, textPaint)
        canvas.drawText("Road", x + width * 0.50f, y + 11f, textPaint)
        y += 16f

        for (pause in trip.pauses.take(5)) {
            if (y > A4_HEIGHT - 24f) break
            val pStart = Instant.ofEpochMilli(pause.startTimeMs).atZone(zone).format(localTimeFormatter)
            val pEnd = Instant.ofEpochMilli(pause.endTimeMs).atZone(zone).format(localTimeFormatter)
            canvas.drawText("$pStart – $pEnd", x + 6f, y + 11f, textPaint)
            canvas.drawText(formatDurationShort(pause.durationSeconds), x + width * 0.30f, y + 11f, textPaint)
            canvas.drawText(pause.roadName.take(32), x + width * 0.50f, y + 11f, textPaint)
            y += 14f
        }
    }

    private fun exportsDir(context: Context): File =
        File(context.applicationContext.cacheDir, "exports").apply { if (!exists()) mkdirs() }

    private fun isoUtc(epochMs: Long): String = isoUtcFormatter.format(Instant.ofEpochMilli(epochMs))

    private fun fileStamp(epochMs: Long): String = fileStampFormatter.format(Instant.ofEpochMilli(epochMs))

    private fun fmtCoord(value: Double): String = String.format(Locale.US, "%.6f", value)

    private fun formatDurationShort(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0L)
        val hours = s / 3600L
        val mins = (s % 3600L) / 60L
        val secs = s % 60L
        return when {
            hours > 0L -> "${hours}h ${mins}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    private fun xmlEscape(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun csvEscape(input: String): String {
        val needsQuotes = input.contains(',') || input.contains('"') || input.contains('\n') || input.contains('\r')
        return if (needsQuotes) "\"${input.replace("\"", "\"\"")}\"" else input
    }
}
