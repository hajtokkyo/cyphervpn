package com.v2ray.ang.ui.mobile.main.component

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.v2ray.ang.core.CypherTrafficAccumulator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Cypher: the Earth globe + speedometer ring (concepts 6+7).
 * Dotted continents from [CypherEarthData] on an orthographic sphere,
 * drawn as a handful of batched point clouds bucketed by depth and
 * colour — no 3D, no blur layers (fake glow = low-alpha strokes),
 * ~30fps cap, so weak phones stay smooth. Static when idle or when
 * the system animator scale is 0 (reduced motion); it only turns
 * while connecting/connected. The ring arc is the smoothed real
 * throughput on a log scale — never a decoration pretending to move.
 *
 * Colour honesty: continents turn green only once connected, and the
 * verified exit country turns blue (area dots plus a marker halo)
 * only while connected with a known [verifiedExitCountry]. Idle,
 * connecting and failed keep magenta continents and claim no country.
 * On connect the globe first turns the verified country into view,
 * then resumes its slow rotation.
 */
private val EarthGreen = Color(0xFF00E676)
private val ExitBlue = Color(0xFF2E9BFF)
private val OceanFill = Color(0xFF04121F)

/** Reused per-frame point buckets, so drawing allocates almost nothing. */
private class EarthBuckets {
    val graticuleBack = ArrayList<Offset>()
    val graticuleFront = Array(2) { ArrayList<Offset>() }
    val landBack = ArrayList<Offset>()
    val landFront = Array(5) { ArrayList<Offset>() }
    val highlightBack = ArrayList<Offset>()
    val highlightFront = Array(3) { ArrayList<Offset>() }

    fun clear() {
        graticuleBack.clear()
        graticuleFront.forEach { it.clear() }
        landBack.clear()
        landFront.forEach { it.clear() }
        highlightBack.clear()
        highlightFront.forEach { it.clear() }
    }
}

@Composable
fun CypherGlobe(
    colors: CypherColors,
    connected: Boolean,
    connecting: Boolean,
    failed: Boolean,
    enabled: Boolean,
    throughputBps: Long,
    verifiedExitCountry: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    centerContent: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
    // The blue claim is gated here as well as at the call site: no
    // connected state or no known country means no highlight at all.
    val highlight = remember(connected, verifiedExitCountry) {
        CypherEarthData.resolveExitHighlight(connected, verifiedExitCountry)
    }
    val highlightMask = remember(highlight) {
        highlight?.let { CypherEarthData.highlightMask(it) }
    }
    val targetPhase = highlight?.let { CypherEarthData.targetPhaseRad(it) }
    var oriented by remember(highlight) { mutableStateOf(false) }

    val animate = (connected || connecting) && !reducedMotion
    // Idle view faces Africa/Europe; a reduced-motion connect jumps
    // straight to the verified country instead of animating to it.
    var phase by remember { mutableFloatStateOf(-0.2f) }
    LaunchedEffect(targetPhase, reducedMotion) {
        if (reducedMotion && targetPhase != null) phase = targetPhase
    }
    LaunchedEffect(animate, targetPhase) {
        if (!animate) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameMillis { frame ->
                if (frame - last >= 33L) { // ~30fps cap
                    val dt = if (last == 0L) 33L else frame - last
                    val target = targetPhase
                    if (target != null && !oriented) {
                        val delta = CypherEarthData.shortestAngleDeltaRad(phase, target)
                        if (delta in -0.002f..0.002f) {
                            phase += delta
                            oriented = true
                        } else {
                            phase += delta * min(1f, dt * 0.0035f)
                        }
                    } else {
                        phase += dt * 0.00012f // slow rotation
                    }
                    last = frame
                }
            }
        }
    }
    val ring by animateFloatAsState(
        targetValue = if (connected) {
            CypherTrafficAccumulator.ringFraction(throughputBps)
        } else {
            0f
        },
        label = "speedRing",
    )
    val mainColor = when {
        connected -> colors.neonCyan
        connecting || failed -> colors.neonMagenta
        else -> colors.neonMagenta.copy(alpha = 0.75f)
    }
    val continentColor = if (connected) EarthGreen else mainColor
    val buckets = remember { EarthBuckets() }

    Box(
        modifier = modifier
            .size(264.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val globeR = size.minDimension * 0.36f
            val ringR = size.minDimension * 0.47f
            val dot = globeR * 0.027f

            // Fake glow, ocean fill and rim: flat circles, no blur layer.
            drawCircle(mainColor.copy(alpha = 0.08f), globeR * 1.18f, center)
            drawCircle(OceanFill, globeR, center)
            drawCircle(
                continentColor.copy(alpha = 0.4f),
                globeR,
                center,
                style = Stroke(1.5f),
            )

            // Orthographic projection of the precomputed unit vectors:
            // spin around Y by phase, then a fixed axial tilt around X.
            val cosPhase = cos(phase.toDouble()).toFloat()
            val sinPhase = sin(phase.toDouble()).toFloat()
            val tilt = 0.35
            val cosTilt = cos(tilt).toFloat()
            val sinTilt = sin(tilt).toFloat()
            buckets.clear()
            for (point in CypherEarthData.graticulePoints) {
                val x = point.x * cosPhase + point.z * sinPhase
                val zSpin = point.z * cosPhase - point.x * sinPhase
                val y = point.y * cosTilt - zSpin * sinTilt
                val z = point.y * sinTilt + zSpin * cosTilt
                val offset = Offset(cx + x * globeR, cy - y * globeR)
                when {
                    z <= 0f -> buckets.graticuleBack.add(offset)
                    z < 0.55f -> buckets.graticuleFront[0].add(offset)
                    else -> buckets.graticuleFront[1].add(offset)
                }
            }
            val land = CypherEarthData.landPoints
            for (i in land.indices) {
                val point = land[i]
                val x = point.x * cosPhase + point.z * sinPhase
                val zSpin = point.z * cosPhase - point.x * sinPhase
                val y = point.y * cosTilt - zSpin * sinTilt
                val z = point.y * sinTilt + zSpin * cosTilt
                val offset = Offset(cx + x * globeR, cy - y * globeR)
                val highlighted = highlightMask != null && highlightMask[i]
                when {
                    z <= 0f ->
                        if (highlighted) buckets.highlightBack.add(offset)
                        else buckets.landBack.add(offset)
                    highlighted ->
                        buckets.highlightFront[min(2, (z * 3f).toInt())].add(offset)
                    else ->
                        buckets.landFront[min(4, (z * 5f).toInt())].add(offset)
                }
            }

            // Back hemisphere first, faint, then the front point clouds.
            drawPoints(
                buckets.graticuleBack, PointMode.Points,
                mainColor.copy(alpha = 0.04f), dot * 0.55f, StrokeCap.Round,
            )
            drawPoints(
                buckets.landBack, PointMode.Points,
                continentColor.copy(alpha = if (connected) 0.07f else 0.05f),
                dot * 0.7f, StrokeCap.Round,
            )
            if (buckets.highlightBack.isNotEmpty()) {
                drawPoints(
                    buckets.highlightBack, PointMode.Points,
                    ExitBlue.copy(alpha = 0.1f), dot * 0.8f, StrokeCap.Round,
                )
            }
            for (bucket in buckets.graticuleFront.indices) {
                drawPoints(
                    buckets.graticuleFront[bucket], PointMode.Points,
                    mainColor.copy(alpha = 0.1f + 0.06f * bucket),
                    dot * 0.55f, StrokeCap.Round,
                )
            }
            for (bucket in buckets.landFront.indices) {
                val alpha = if (connected) {
                    0.38f + 0.15f * bucket
                } else {
                    0.22f + 0.13f * bucket
                }
                drawPoints(
                    buckets.landFront[bucket], PointMode.Points,
                    continentColor.copy(alpha = alpha),
                    dot * (0.8f + 0.1f * bucket), StrokeCap.Round,
                )
            }
            for (bucket in buckets.highlightFront.indices) {
                drawPoints(
                    buckets.highlightFront[bucket], PointMode.Points,
                    ExitBlue.copy(alpha = 0.65f + 0.15f * bucket),
                    dot * 1.35f, StrokeCap.Round,
                )
            }

            // Verified-country marker: halo, ring and core on the
            // centroid, only while that side of the Earth faces us.
            if (highlight != null) {
                val x = highlight.x * cosPhase + highlight.z * sinPhase
                val zSpin = highlight.z * cosPhase - highlight.x * sinPhase
                val y = highlight.y * cosTilt - zSpin * sinTilt
                val z = highlight.y * sinTilt + zSpin * cosTilt
                if (z > 0.08f) {
                    val marker = Offset(cx + x * globeR, cy - y * globeR)
                    drawCircle(ExitBlue.copy(alpha = 0.16f), globeR * 0.11f, marker)
                    drawCircle(
                        ExitBlue.copy(alpha = 0.85f),
                        globeR * 0.065f,
                        marker,
                        style = Stroke(2f),
                    )
                    drawCircle(Color.White, globeR * 0.022f, marker)
                    drawCircle(ExitBlue, globeR * 0.013f, marker)
                }
            }

            // Speedometer ring: track + real-throughput arc.
            drawArc(
                color = colors.cardBorder,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(cx - ringR, cy - ringR),
                size = Size(ringR * 2, ringR * 2),
                style = Stroke(width = 10f, cap = StrokeCap.Round),
            )
            if (ring > 0f || connecting) {
                drawArc(
                    color = mainColor.copy(alpha = 0.25f),
                    startAngle = 135f,
                    sweepAngle = 270f * if (connecting) 0.15f else ring,
                    useCenter = false,
                    topLeft = Offset(cx - ringR, cy - ringR),
                    size = Size(ringR * 2, ringR * 2),
                    style = Stroke(width = 18f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = mainColor,
                    startAngle = 135f,
                    sweepAngle = 270f * if (connecting) 0.15f else ring,
                    useCenter = false,
                    topLeft = Offset(cx - ringR, cy - ringR),
                    size = Size(ringR * 2, ringR * 2),
                    style = Stroke(width = 10f, cap = StrokeCap.Round),
                )
            }
        }
        centerContent()
    }
}
