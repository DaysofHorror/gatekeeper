package uk.co.bedroomcodestudios.gatekeeper.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import uk.co.bedroomcodestudios.gatekeeper.data.RoomReading
import uk.co.bedroomcodestudios.gatekeeper.wifi.House
import uk.co.bedroomcodestudios.gatekeeper.wifi.Room
import uk.co.bedroomcodestudios.gatekeeper.wifi.WifiSampler
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val WALL = 0.45f          // height of the cut-away walls, metres
private const val GAP_TOGETHER = 2.7f   // upstairs sitting on top of downstairs
private const val GAP_APART = 9.2f      // floors pulled apart so every room is visible

private val COS30 = cos(Math.toRadians(30.0)).toFloat()
private val SIN30 = sin(Math.toRadians(30.0)).toFloat()

private fun darker(c: Color, f: Float) = Color(c.red * f, c.green * f, c.blue * f, c.alpha)

/**
 * A 3D cut-away of a 2-bed terrace drawn in isometric view. Each room is a low box whose
 * colour shows the measured Wi-Fi strength. Tap a room to select it.
 */
@Composable
fun HouseMap3D(
    readings: Map<String, RoomReading>,
    selected: String?,
    measuring: Boolean,
    apart: Boolean,
    onRoomTap: (String) -> Unit,
) {
    val gap by animateFloatAsState(
        targetValue = if (apart) GAP_APART else GAP_TOGETHER,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 120f),
        label = "floorGap",
    )
    val pulse = rememberInfiniteTransition(label = "housePulse")
    val wave by pulse.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "routerWave",
    )
    val glow by pulse.animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "measureGlow",
    )

    // Colours fade smoothly when a reading changes.
    val roomColours = House.rooms.associate { room ->
        val target = WifiSampler.colour(readings[room.id]?.avg)
        room.id to animateColorAsStateCompat(target)
    }

    val holder = remember { LayoutHolder() }
    val tapHandler by rememberUpdatedState(onRoomTap)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(460.dp)
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val l = holder.layout ?: return@detectTapGestures
                    // Upstairs is drawn on top, so test it first.
                    val hit = House.rooms.sortedByDescending { it.floor }.firstOrNull { room ->
                        inside(tap, l.topFace(room))
                    }
                    if (hit != null) tapHandler(hit.id)
                }
            }
    ) {
        // Fit the whole house into the canvas (re-fits smoothly as the floors move).
        val maxZ = gap + WALL
        val pts = listOf(
            iso(0f, 0f, 0f), iso(House.WIDTH, 0f, 0f), iso(0f, House.DEPTH, 0f), iso(House.WIDTH, House.DEPTH, 0f),
            iso(0f, 0f, maxZ), iso(House.WIDTH, 0f, maxZ), iso(0f, House.DEPTH, maxZ), iso(House.WIDTH, House.DEPTH, maxZ),
        )
        val minX = pts.minOf { it.x }
        val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }
        val maxY = pts.maxOf { it.y }
        val pad = 18f
        val scale = min((size.width - pad * 2) / (maxX - minX), (size.height - pad * 2) / (maxY - minY))
        val ox = pad - minX * scale + (size.width - pad * 2 - (maxX - minX) * scale) / 2f
        val oy = pad - minY * scale + (size.height - pad * 2 - (maxY - minY) * scale) / 2f
        val l = Layout(scale, ox, oy, gap)
        holder.layout = l

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GK.Text.toArgb()
            textSize = 11.5f * density
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
        }
        val valuePaint = Paint(labelPaint).apply {
            textSize = 10.5f * density
            typeface = Typeface.DEFAULT
        }

        for (floor in 0..1) {
            val base = if (floor == 0) 0f else gap
            // Floor slab outline (the whole footprint).
            val slab = listOf(
                l.p(0f, 0f, base), l.p(House.WIDTH, 0f, base), l.p(House.WIDTH, 8f, base),
                l.p(3f, 8f, base), l.p(3f, House.DEPTH, base), l.p(0f, House.DEPTH, base),
            )
            drawPath(poly(slab), GK.Panel)

            // Back rooms first, front rooms last (painter's order).
            House.rooms.filter { it.floor == floor }
                .sortedBy { (it.x0 + it.x1) / 2f + (House.DEPTH - (it.y0 + it.y1) / 2f) }
                .forEach { room ->
                    val c = roomColours[room.id] ?: GK.Card
                    val isSel = room.id == selected
                    val fill = if (isSel && measuring) c.copy(alpha = glow) else c
                    val top = base + WALL
                    // Front wall (faces the street / viewer's right-bottom)
                    drawPath(
                        poly(listOf(l.p(room.x0, room.y0, base), l.p(room.x1, room.y0, base), l.p(room.x1, room.y0, top), l.p(room.x0, room.y0, top))),
                        darker(fill, 0.62f),
                    )
                    // Side wall
                    drawPath(
                        poly(listOf(l.p(room.x1, room.y1, base), l.p(room.x1, room.y0, base), l.p(room.x1, room.y0, top), l.p(room.x1, room.y1, top))),
                        darker(fill, 0.45f),
                    )
                    // Floor of the room (top face)
                    val face = l.topFace(room)
                    drawPath(poly(face), fill.copy(alpha = if (readings[room.id] == null) 0.55f else 0.92f))
                    drawPath(poly(face), if (isSel) GK.Gold else Color.Black.copy(alpha = 0.35f), style = Stroke(width = if (isSel) 4f else 1.5f))

                    // Label
                    val cx = face.map { it.x }.average().toFloat()
                    val cy = face.map { it.y }.average().toFloat()
                    val r = readings[room.id]
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawText(room.name, cx, cy - 2f, labelPaint)
                        canvas.nativeCanvas.drawText(
                            if (r != null) "${r.avg} dBm · ${WifiSampler.label(r.avg)}" else "Tap to measure",
                            cx, cy + 12f * density, valuePaint,
                        )
                    }

                    // Router with expanding Wi-Fi rings
                    if (room.router) {
                        val rp = l.p(room.x0 + (room.x1 - room.x0) * 0.75f, room.y0 + 0.9f, top)
                        for (i in 0 until 3) {
                            val p = (wave + i / 3f) % 1f
                            drawCircle(GK.Gold.copy(alpha = (1f - p) * 0.8f), radius = 6f + p * 46f * (scale / 25f), center = rp, style = Stroke(2.5f))
                        }
                        drawCircle(GK.Gold, radius = 7f, center = rp)
                        drawCircle(GK.Night, radius = 3f, center = rp)
                    }
                }
        }
    }
}

@Composable
private fun animateColorAsStateCompat(target: Color): Color {
    val c by androidx.compose.animation.animateColorAsState(target, tween(600), label = "roomColour")
    return c
}

/** Converts house metres to screen pixels for the current scale and floor gap. */
private class Layout(val scale: Float, val ox: Float, val oy: Float, val gap: Float) {
    fun p(x: Float, y: Float, z: Float): Offset {
        val iso = iso(x, House.DEPTH - y, z)
        return Offset(ox + iso.x * scale, oy + iso.y * scale)
    }

    fun topFace(room: Room): List<Offset> {
        val z = (if (room.floor == 0) 0f else gap) + WALL
        return listOf(p(room.x0, room.y1, z), p(room.x1, room.y1, z), p(room.x1, room.y0, z), p(room.x0, room.y0, z))
    }
}

/** Isometric projection: x across, y towards the viewer, z up. */
private fun iso(x: Float, y: Float, z: Float): Offset = Offset((x - y) * COS30, (x + y) * SIN30 - z)

private fun poly(points: List<Offset>): Path = Path().apply {
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    close()
}

private fun inside(p: Offset, poly: List<Offset>): Boolean {
    var c = false
    var j = poly.size - 1
    for (i in poly.indices) {
        val a = poly[i]
        val b = poly[j]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) c = !c
        j = i
    }
    return c
}

private class LayoutHolder {
    var layout: Layout? = null
}
