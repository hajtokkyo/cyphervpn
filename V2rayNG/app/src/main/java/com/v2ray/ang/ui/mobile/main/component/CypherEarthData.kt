package com.v2ray.ang.ui.mobile.main.component

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Cypher: the Earth data behind [CypherGlobe] — a deterministic dotted
 * continent point cloud plus the verified-exit-country highlight table.
 *
 * Continents are simplified coastline polygons (lon/lat degrees) sampled
 * on a fixed 2.3° grid once, lazily; no assets, no 3D, no per-frame
 * geography. Country highlights are approximate centroids with a
 * highlight radius in degrees: land points inside the radius turn blue
 * and a marker sits on the centroid. That is an honest approximation of
 * the country area, never a surveyed border.
 */

/** One dotted-land point: geographic position plus its unit-sphere vector. */
internal data class EarthLandPoint(
    val latDeg: Double,
    val lonDeg: Double,
    val x: Float,
    val y: Float,
    val z: Float,
)

/** Approximate area of one exit country: centroid plus highlight radius. */
internal data class ExitCountryHighlight(
    val code: String,
    val latDeg: Double,
    val lonDeg: Double,
    val radiusDeg: Double,
) {
    val x: Float = unitX(latDeg, lonDeg)
    val y: Float = unitY(latDeg)
    val z: Float = unitZ(latDeg, lonDeg)
}

private fun unitX(latDeg: Double, lonDeg: Double): Float =
    (cos(Math.toRadians(latDeg)) * sin(Math.toRadians(lonDeg))).toFloat()

private fun unitY(latDeg: Double): Float = sin(Math.toRadians(latDeg)).toFloat()

private fun unitZ(latDeg: Double, lonDeg: Double): Float =
    (cos(Math.toRadians(latDeg)) * cos(Math.toRadians(lonDeg))).toFloat()

internal object CypherEarthData {

    /** Grid step for the continent dots; ~2,800 points over the sphere. */
    private const val GRID_STEP_DEG = 2.3

    /**
     * Where the verified country sits after the globe turns to it:
     * right of the centre icon, never hidden behind it.
     */
    private const val HIGHLIGHT_OFFSET_RAD = 0.45f

    /** Dotted continents, generated once from the coastline polygons. */
    val landPoints: List<EarthLandPoint> by lazy { buildLandPoints() }

    /** Sparse lat/lon graticule dots for the ocean, so the sphere reads round. */
    val graticulePoints: List<EarthLandPoint> by lazy {
        buildList {
            var lat = -60.0
            while (lat <= 75.0) {
                var lon = -180.0
                while (lon < 180.0) {
                    add(landPoint(lat, lon))
                    lon += 15.0
                }
                lat += 15.0
            }
        }
    }

    /** Trimmed upper-case ISO code, with the common UK alias folded to GB. */
    fun normalizeCountryCode(raw: String?): String? {
        val code = raw?.trim()?.uppercase().orEmpty()
        if (code.length != 2 || !code.all { it in 'A'..'Z' }) return null
        return if (code == "UK") "GB" else code
    }

    /** The highlight area for a code, or null when the code is unknown. */
    fun countryHighlight(raw: String?): ExitCountryHighlight? =
        normalizeCountryCode(raw)?.let { COUNTRIES[it] }

    /**
     * The one gate for the blue country claim: only a connected globe
     * with a known verified exit country highlights anything. Unknown
     * or missing codes highlight nothing — never a guessed country.
     */
    fun resolveExitHighlight(
        connected: Boolean,
        verifiedExitCountry: String?,
    ): ExitCountryHighlight? =
        if (connected) countryHighlight(verifiedExitCountry) else null

    /**
     * Per-land-point membership of the highlight area (same index order
     * as [landPoints]). Tiny states can fall between grid dots, so when
     * no point lands inside the radius the nearest land point is used —
     * the blue claim stays on the right island, never disappears.
     */
    fun highlightMask(highlight: ExitCountryHighlight): BooleanArray {
        val points = landPoints
        val mask = BooleanArray(points.size)
        val cosRadius = cos(Math.toRadians(highlight.radiusDeg)).toFloat()
        var nearest = -1
        var nearestDot = -2f
        var any = false
        for (i in points.indices) {
            val p = points[i]
            val dot = p.x * highlight.x + p.y * highlight.y + p.z * highlight.z
            if (dot >= cosRadius) {
                mask[i] = true
                any = true
            }
            if (dot > nearestDot) {
                nearestDot = dot
                nearest = i
            }
        }
        if (!any && nearest >= 0) mask[nearest] = true
        return mask
    }

    /** Globe rotation phase that brings the country to the highlight offset. */
    fun targetPhaseRad(highlight: ExitCountryHighlight): Float =
        HIGHLIGHT_OFFSET_RAD - Math.toRadians(highlight.lonDeg).toFloat()

    /** Signed shortest rotation from [from] to [to], in (-π, π]. */
    fun shortestAngleDeltaRad(from: Float, to: Float): Float {
        val twoPi = (2.0 * PI).toFloat()
        var delta = (to - from) % twoPi
        if (delta > PI) delta -= twoPi
        if (delta <= -PI) delta += twoPi
        return delta
    }

    /** Land-dot count inside a lat/lon box; coverage checks and tests. */
    fun landPointCountInBox(
        latMin: Double,
        latMax: Double,
        lonMin: Double,
        lonMax: Double,
    ): Int = landPoints.count {
        it.latDeg in latMin..latMax && it.lonDeg in lonMin..lonMax
    }

    private fun landPoint(latDeg: Double, lonDeg: Double) = EarthLandPoint(
        latDeg = latDeg,
        lonDeg = lonDeg,
        x = unitX(latDeg, lonDeg),
        y = unitY(latDeg),
        z = unitZ(latDeg, lonDeg),
    )

    private fun buildLandPoints(): List<EarthLandPoint> {
        // Bounding boxes first: most grid cells reject every polygon fast.
        val boxes = COASTLINES.map { poly ->
            var lonMin = Double.MAX_VALUE
            var lonMax = -Double.MAX_VALUE
            var latMin = Double.MAX_VALUE
            var latMax = -Double.MAX_VALUE
            var i = 0
            while (i < poly.size) {
                lonMin = minOf(lonMin, poly[i])
                lonMax = maxOf(lonMax, poly[i])
                latMin = minOf(latMin, poly[i + 1])
                latMax = maxOf(latMax, poly[i + 1])
                i += 2
            }
            doubleArrayOf(lonMin, lonMax, latMin, latMax)
        }
        return buildList {
            var lat = -56.0
            while (lat <= 82.0) {
                var lon = -180.0
                while (lon < 180.0) {
                    if (isLand(lon, lat, boxes)) add(landPoint(lat, lon))
                    lon += GRID_STEP_DEG
                }
                lat += GRID_STEP_DEG
            }
        }
    }

    private fun isLand(lon: Double, lat: Double, boxes: List<DoubleArray>): Boolean {
        for (index in COASTLINES.indices) {
            val box = boxes[index]
            if (lon < box[0] || lon > box[1] || lat < box[2] || lat > box[3]) continue
            if (inPolygon(lon, lat, COASTLINES[index])) return true
        }
        for (island in ISLANDS) {
            val dLon = (lon - island[0]) / island[2]
            val dLat = (lat - island[1]) / island[3]
            if (dLon * dLon + dLat * dLat <= 1.0) return true
        }
        return false
    }

    /** Even-odd ray cast over a flat lon/lat polygon. */
    private fun inPolygon(lon: Double, lat: Double, poly: DoubleArray): Boolean {
        var inside = false
        var j = poly.size - 2
        var i = 0
        while (i < poly.size) {
            val xi = poly[i]
            val yi = poly[i + 1]
            val xj = poly[j]
            val yj = poly[j + 1]
            if ((yi > lat) != (yj > lat)) {
                val xCross = xi + (lat - yi) * (xj - xi) / (yj - yi)
                if (lon < xCross) inside = !inside
            }
            j = i
            i += 2
        }
        return inside
    }

    /**
     * Simplified coastlines as flat lon,lat pairs, traced so the shape
     * stays recognisable at globe size: Americas, Africa, Eurasia
     * (Europe through Siberia, Arabia, India, SE Asia), Australia and
     * the large islands. Antarctica is omitted; the tilt hides it.
     */
    private val COASTLINES: List<DoubleArray> = listOf(
        // North America (with Central America)
        doubleArrayOf(
            -168.0, 66.0, -156.0, 71.0, -141.0, 70.0, -128.0, 70.0, -118.0, 69.0,
            -108.0, 68.0, -98.0, 69.0, -92.0, 66.0, -94.0, 60.0, -93.0, 55.0,
            -90.0, 51.0, -85.0, 52.0, -82.0, 55.0, -78.0, 58.0, -77.0, 62.0,
            -72.0, 62.0, -65.0, 60.0, -60.0, 55.0, -65.0, 50.0, -60.0, 46.0,
            -68.0, 44.0, -70.0, 42.0, -74.0, 40.0, -76.0, 37.0, -76.0, 35.0,
            -80.0, 32.0, -81.0, 26.0, -82.0, 28.0, -84.0, 30.0, -87.0, 30.0,
            -89.0, 29.0, -94.0, 29.0, -97.0, 26.0, -97.0, 22.0, -94.0, 18.0,
            -91.0, 19.0, -88.0, 21.0, -87.0, 16.0, -83.0, 15.0, -83.0, 9.0,
            -79.0, 9.0, -77.0, 7.0, -83.0, 8.0, -86.0, 12.0, -90.0, 14.0,
            -95.0, 16.0, -102.0, 18.0, -105.0, 20.0, -108.0, 23.0, -110.0, 24.0,
            -114.0, 29.0, -117.0, 33.0, -120.0, 34.0, -122.0, 37.0, -124.0, 40.0,
            -124.0, 46.0, -123.0, 48.0, -128.0, 51.0, -132.0, 54.0, -136.0, 57.0,
            -145.0, 60.0, -152.0, 58.0, -158.0, 56.0, -162.0, 58.0, -165.0, 60.0,
        ),
        // Baja California
        doubleArrayOf(-117.0, 32.0, -114.0, 29.0, -110.0, 24.0, -109.0, 23.0, -112.0, 27.0, -115.0, 31.0),
        // Greenland
        doubleArrayOf(
            -58.0, 64.0, -52.0, 60.0, -44.0, 60.0, -40.0, 63.0, -32.0, 68.0,
            -22.0, 70.0, -20.0, 76.0, -28.0, 80.0, -45.0, 80.0, -58.0, 76.0, -56.0, 70.0,
        ),
        // South America
        doubleArrayOf(
            -77.0, 7.0, -75.0, 10.0, -72.0, 12.0, -64.0, 10.0, -60.0, 8.0,
            -52.0, 5.0, -50.0, 0.0, -44.0, -3.0, -35.0, -8.0, -39.0, -13.0,
            -40.0, -20.0, -42.0, -23.0, -48.0, -26.0, -52.0, -33.0, -57.0, -38.0,
            -62.0, -39.0, -65.0, -41.0, -65.0, -45.0, -67.0, -50.0, -68.0, -54.0,
            -71.0, -54.0, -74.0, -50.0, -73.0, -44.0, -73.0, -37.0, -71.0, -30.0,
            -70.0, -20.0, -70.0, -18.0, -75.0, -15.0, -77.0, -12.0, -80.0, -6.0,
            -80.0, -1.0, -77.0, 3.0,
        ),
        // Africa
        doubleArrayOf(
            -6.0, 35.0, 0.0, 36.0, 10.0, 37.0, 11.0, 34.0, 20.0, 32.0,
            30.0, 31.0, 32.0, 31.0, 34.0, 28.0, 35.0, 24.0, 38.0, 20.0,
            40.0, 15.0, 43.0, 12.0, 48.0, 11.0, 51.0, 12.0, 51.0, 10.0,
            48.0, 5.0, 42.0, -2.0, 40.0, -8.0, 39.0, -15.0, 36.0, -20.0,
            35.0, -24.0, 32.0, -28.0, 27.0, -34.0, 20.0, -35.0, 17.0, -32.0,
            14.0, -22.0, 12.0, -15.0, 13.0, -10.0, 9.0, -1.0, 9.0, 4.0,
            4.0, 6.0, -2.0, 5.0, -7.0, 4.0, -13.0, 8.0, -16.0, 12.0,
            -17.0, 15.0, -16.0, 20.0, -15.0, 25.0, -13.0, 28.0, -9.0, 31.0,
        ),
        // Madagascar
        doubleArrayOf(44.0, -16.0, 47.0, -14.0, 50.0, -16.0, 49.0, -20.0, 47.0, -24.0, 45.0, -25.0, 44.0, -22.0, 43.0, -18.0),
        // Eurasia: Iberia, Mediterranean, Arabia, India, SE Asia, Pacific
        // coast, Siberia, Scandinavia, Baltic, back to Iberia.
        doubleArrayOf(
            -9.0, 43.0, -9.0, 37.0, -6.0, 36.0, -2.0, 37.0, 0.0, 39.0,
            3.0, 42.0, 7.0, 44.0, 10.0, 44.0, 12.0, 42.0, 13.0, 41.0,
            15.0, 40.0, 16.0, 38.0, 17.0, 39.0, 18.0, 40.0, 17.0, 41.0,
            14.0, 42.0, 13.0, 45.0, 15.0, 45.0, 19.0, 42.0, 20.0, 40.0,
            22.0, 37.0, 23.0, 36.0, 24.0, 38.0, 26.0, 38.0, 27.0, 37.0,
            30.0, 36.0, 36.0, 36.0, 36.0, 33.0, 34.0, 31.0, 35.0, 29.0,
            38.0, 24.0, 40.0, 20.0, 42.0, 15.0, 43.0, 12.0, 45.0, 12.0,
            52.0, 15.0, 55.0, 17.0, 59.0, 22.0, 57.0, 26.0, 52.0, 25.0,
            50.0, 26.0, 48.0, 28.0, 48.0, 30.0, 50.0, 29.0, 54.0, 26.0,
            57.0, 27.0, 61.0, 25.0, 66.0, 25.0, 68.0, 23.0, 72.0, 20.0,
            73.0, 16.0, 76.0, 10.0, 77.0, 8.0, 80.0, 10.0, 80.0, 13.0,
            84.0, 18.0, 88.0, 22.0, 92.0, 22.0, 92.0, 16.0, 94.0, 16.0,
            98.0, 10.0, 100.0, 6.0, 103.0, 1.0, 104.0, 2.0, 103.0, 5.0,
            100.0, 8.0, 100.0, 13.0, 103.0, 9.0, 105.0, 9.0, 107.0, 11.0,
            109.0, 13.0, 109.0, 15.0, 106.0, 20.0, 108.0, 21.0, 110.0, 20.0,
            113.0, 22.0, 118.0, 25.0, 120.0, 28.0, 122.0, 31.0, 120.0, 34.0,
            122.0, 37.0, 119.0, 39.0, 122.0, 39.0, 126.0, 38.0, 129.0, 35.0,
            129.0, 38.0, 127.0, 40.0, 130.0, 42.0, 132.0, 43.0, 135.0, 45.0,
            138.0, 46.0, 141.0, 50.0, 142.0, 53.0, 140.0, 56.0, 142.0, 59.0,
            150.0, 60.0, 156.0, 58.0, 158.0, 53.0, 160.0, 55.0, 162.0, 60.0,
            170.0, 64.0, 178.0, 65.0, 173.0, 68.0, 162.0, 70.0, 155.0, 71.0,
            140.0, 72.0, 130.0, 72.0, 115.0, 73.0, 105.0, 77.0, 95.0, 76.0,
            85.0, 73.0, 75.0, 72.0, 68.0, 69.0, 60.0, 69.0, 50.0, 68.0,
            44.0, 67.0, 40.0, 66.0, 35.0, 65.0, 33.0, 67.0, 31.0, 70.0,
            25.0, 71.0, 18.0, 69.0, 14.0, 67.0, 11.0, 65.0, 8.0, 63.0,
            5.0, 61.0, 5.0, 58.0, 7.0, 58.0, 11.0, 59.0, 12.0, 56.0,
            16.0, 56.0, 17.0, 59.0, 18.0, 61.0, 17.0, 63.0, 21.0, 65.0,
            23.0, 66.0, 25.0, 65.0, 23.0, 63.0, 21.0, 61.0, 22.0, 60.0,
            28.0, 60.0, 30.0, 60.0, 28.0, 59.0, 24.0, 59.0, 21.0, 57.0,
            21.0, 56.0, 18.0, 55.0, 14.0, 54.0, 8.0, 54.0, 5.0, 53.0,
            2.0, 51.0, 0.0, 49.0, -1.0, 46.0, -2.0, 44.0,
        ),
        // Great Britain and Ireland
        doubleArrayOf(-5.0, 50.0, -3.0, 53.0, -5.0, 55.0, -3.0, 58.0, -1.0, 57.0, 0.0, 54.0, 1.0, 51.0),
        doubleArrayOf(-10.0, 52.0, -6.0, 52.0, -6.0, 55.0, -8.0, 55.0, -10.0, 54.0),
        // Japan
        doubleArrayOf(
            130.0, 31.0, 133.0, 34.0, 137.0, 35.0, 140.0, 36.0, 141.0, 40.0,
            142.0, 44.0, 140.0, 42.0, 139.0, 38.0, 136.0, 35.0, 132.0, 33.0, 130.0, 32.0,
        ),
        // Sumatra, Java, New Guinea
        doubleArrayOf(95.0, 5.0, 100.0, 0.0, 104.0, -3.0, 106.0, -6.0, 102.0, -4.0, 98.0, 2.0),
        doubleArrayOf(106.0, -6.0, 114.0, -7.0, 114.0, -9.0, 106.0, -8.0),
        doubleArrayOf(
            131.0, -1.0, 136.0, -2.0, 141.0, -3.0, 146.0, -6.0, 150.0, -9.0,
            147.0, -9.0, 142.0, -8.0, 137.0, -7.0, 132.0, -4.0,
        ),
        // Australia
        doubleArrayOf(
            114.0, -22.0, 113.0, -26.0, 115.0, -34.0, 118.0, -35.0, 124.0, -33.0,
            130.0, -32.0, 135.0, -35.0, 138.0, -35.0, 140.0, -38.0, 145.0, -38.0,
            150.0, -37.0, 153.0, -32.0, 153.0, -27.0, 151.0, -24.0, 149.0, -20.0,
            146.0, -19.0, 143.0, -15.0, 142.0, -11.0, 141.0, -17.0, 136.0, -15.0,
            135.0, -12.0, 132.0, -11.0, 130.0, -13.0, 126.0, -14.0, 122.0, -17.0, 118.0, -20.0,
        ),
    )

    /** Island blobs as lon, lat, radiusLon, radiusLat in degrees. */
    private val ISLANDS: List<DoubleArray> = listOf(
        doubleArrayOf(-110.0, 73.0, 6.0, 2.5), // Canadian Arctic islands
        doubleArrayOf(-95.0, 73.0, 6.0, 2.5),
        doubleArrayOf(-85.0, 70.0, 5.0, 2.0),
        doubleArrayOf(-18.0, 65.0, 4.0, 2.0), // Iceland
        doubleArrayOf(-78.0, 21.0, 4.0, 1.5), // Cuba
        doubleArrayOf(-71.0, 19.0, 2.5, 1.5), // Hispaniola
        doubleArrayOf(114.0, 1.0, 6.0, 4.0), // Borneo
        doubleArrayOf(120.0, -1.0, 3.0, 2.5), // Sulawesi
        doubleArrayOf(122.0, 13.0, 2.5, 4.0), // Philippines
        doubleArrayOf(121.0, 17.0, 2.0, 2.5),
        doubleArrayOf(81.0, 8.0, 1.5, 2.0), // Sri Lanka
        doubleArrayOf(143.0, 50.0, 1.5, 4.0), // Sakhalin
        doubleArrayOf(147.0, -42.0, 2.0, 1.5), // Tasmania
        doubleArrayOf(168.0, -46.0, 2.0, 2.0), // New Zealand
        doubleArrayOf(173.0, -42.0, 2.0, 2.0),
        doubleArrayOf(176.0, -38.0, 2.0, 2.5),
    )

    /**
     * Exit-country areas covering the Psiphon egress set and the broad
     * Cloudflare/WARP country set: code to centroid lat/lon and the
     * highlight radius in degrees.
     */
    private val COUNTRIES: Map<String, ExitCountryHighlight> = listOf(
        // Likely exits first: the Aether h2/h3 set.
        country("NL", 52.2, 5.3, 2.6),
        country("GB", 54.0, -2.5, 3.8),
        country("FI", 64.0, 26.0, 5.0),
        country("US", 39.5, -98.5, 14.0),
        country("DE", 51.1, 10.4, 4.2),
        // Europe
        country("FR", 46.6, 2.5, 4.6),
        country("ES", 40.2, -3.6, 4.4),
        country("IT", 42.8, 12.8, 4.2),
        country("PT", 39.6, -8.0, 2.6),
        country("IE", 53.2, -8.2, 2.6),
        country("BE", 50.6, 4.6, 1.8),
        country("CH", 46.8, 8.2, 2.0),
        country("AT", 47.6, 14.1, 2.8),
        country("DK", 56.0, 10.0, 2.4),
        country("NO", 64.5, 11.5, 6.0),
        country("SE", 62.0, 15.0, 5.5),
        country("PL", 51.9, 19.4, 4.4),
        country("CZ", 49.8, 15.5, 2.6),
        country("SK", 48.7, 19.7, 2.2),
        country("HU", 47.2, 19.5, 2.6),
        country("RO", 45.9, 25.0, 3.6),
        country("BG", 42.8, 25.5, 2.8),
        country("HR", 45.3, 16.4, 2.6),
        country("RS", 44.0, 20.8, 2.4),
        country("BA", 44.2, 17.7, 2.0),
        country("SI", 46.1, 14.8, 1.6),
        country("GR", 39.1, 22.0, 3.0),
        country("EE", 58.7, 25.0, 2.0),
        country("LV", 56.9, 24.6, 2.4),
        country("LT", 56.0, 23.9, 2.4),
        country("UA", 48.4, 31.5, 5.5),
        country("BY", 53.5, 28.0, 3.8),
        country("MD", 47.4, 28.4, 1.8),
        country("AL", 41.1, 20.0, 1.8),
        country("MK", 41.6, 21.7, 1.6),
        country("ME", 42.8, 19.2, 1.4),
        country("IS", 65.0, -18.7, 3.0),
        country("LU", 49.8, 6.1, 1.2),
        country("MT", 35.9, 14.4, 1.0),
        country("CY", 35.1, 33.4, 1.4),
        // Middle East and Africa
        country("TR", 39.0, 35.2, 5.5),
        country("IL", 31.0, 34.9, 1.8),
        country("AE", 24.2, 54.3, 2.8),
        country("SA", 24.6, 45.1, 7.0),
        country("QA", 25.3, 51.2, 1.6),
        country("EG", 26.8, 30.8, 6.0),
        country("MA", 31.8, -6.0, 4.2),
        country("DZ", 28.0, 1.7, 7.5),
        country("TN", 33.9, 9.6, 2.6),
        country("NG", 9.6, 7.5, 5.0),
        country("KE", 0.5, 37.9, 4.2),
        country("ZA", -29.0, 25.0, 6.0),
        country("GH", 7.9, -1.2, 3.2),
        country("ET", 9.1, 40.5, 5.5),
        country("AO", -12.3, 17.9, 6.0),
        // Americas
        country("CA", 56.5, -106.0, 15.0),
        country("MX", 23.6, -102.6, 7.5),
        country("BR", -10.8, -52.9, 13.0),
        country("AR", -38.4, -63.6, 9.0),
        country("CL", -33.5, -70.7, 6.0),
        country("CO", 3.4, -73.1, 5.5),
        country("PE", -9.2, -75.0, 6.5),
        country("VE", 7.1, -66.2, 5.0),
        country("EC", -1.8, -78.2, 3.2),
        country("UY", -32.5, -55.8, 2.6),
        country("PY", -23.4, -58.4, 3.4),
        country("BO", -16.3, -63.6, 5.5),
        country("CR", 9.7, -84.0, 2.0),
        country("PA", 8.5, -80.8, 2.4),
        country("GT", 15.5, -90.3, 2.6),
        country("DO", 18.7, -70.2, 2.0),
        country("PR", 18.2, -66.5, 1.4),
        country("JM", 18.1, -77.3, 1.4),
        country("BS", 25.0, -77.4, 2.0),
        country("TT", 10.4, -61.3, 1.0),
        // Asia and Oceania
        country("RU", 60.0, 90.0, 20.0),
        country("CN", 34.0, 104.0, 13.0),
        country("JP", 37.5, 138.5, 5.0),
        country("KR", 36.4, 127.9, 2.8),
        country("TW", 23.7, 121.0, 2.0),
        country("HK", 22.3, 114.2, 1.0),
        country("SG", 1.35, 103.8, 1.0),
        country("MY", 4.2, 102.0, 4.0),
        country("ID", -2.5, 118.0, 9.0),
        country("TH", 15.9, 101.0, 4.6),
        country("VN", 14.1, 108.3, 4.6),
        country("PH", 12.9, 121.8, 4.6),
        country("IN", 21.1, 78.4, 9.0),
        country("PK", 30.4, 69.3, 5.5),
        country("BD", 23.7, 90.4, 2.8),
        country("LK", 7.9, 80.7, 1.8),
        country("NP", 28.4, 84.1, 2.8),
        country("KZ", 48.2, 67.0, 10.0),
        country("AU", -25.3, 133.8, 12.0),
        country("NZ", -41.8, 172.8, 4.6),
        country("IR", 32.4, 53.7, 6.5),
        country("IQ", 33.2, 43.7, 4.2),
        country("AF", 33.9, 67.7, 5.0),
        country("GE", 42.3, 43.7, 2.2),
        country("AM", 40.1, 44.9, 1.8),
        country("AZ", 40.1, 47.6, 2.4),
        country("UZ", 41.4, 64.6, 5.5),
        country("MN", 46.9, 103.8, 7.5),
        country("MM", 21.9, 96.0, 5.0),
        country("KH", 12.6, 105.0, 3.0),
        country("LA", 19.9, 102.5, 3.4),
    ).associateBy { it.code }

    private fun country(
        code: String,
        latDeg: Double,
        lonDeg: Double,
        radiusDeg: Double,
    ) = ExitCountryHighlight(code, latDeg, lonDeg, radiusDeg)

    /** Every known exit-country code, for validation and tests. */
    val knownCountryCodes: Set<String> get() = COUNTRIES.keys
}
