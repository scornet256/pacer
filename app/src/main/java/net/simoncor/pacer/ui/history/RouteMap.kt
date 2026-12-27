package net.simoncor.pacer.ui.history

import android.graphics.Color
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint
import net.simoncor.pacer.ui.theme.LocalAccents
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** For walking, in the graphs, the ring and on the map. */
val walkColor: androidx.compose.ui.graphics.Color
    @Composable get() = LocalAccents.current.warning

// OpenFreeMap: OpenStreetMap vector tiles, free for apps, no key.
internal const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
internal const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

private const val FADE_MS = 200
private const val MAX_COVER_MS = 1_000L

/** A MapView that follows the screen's lifecycle and is destroyed with the composable; [blank] is its colour while empty. */
@Composable
internal fun rememberMapView(blank: Int): PacerMapView {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        // Loads the native library, so only once a map is needed; later calls do nothing.
        MapLibre.getInstance(context)
        val options = MapLibreMapOptions.createFromAttributes(context).foregroundLoadColor(blank)
        PacerMapView(context, options).apply { onCreate(null) }
    }
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }
    return mapView
}

/**
 * The route on an OpenStreetMap map: running solid, walking dashed, start and finish marked. [mark] is one more place to
 * point out.
 */
@Composable
fun RouteMap(route: Route, mark: () -> LatLon?, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val runColor = MaterialTheme.colorScheme.primary.toArgb()
    val walkArgb = walkColor.toArgb()
    val padding = with(LocalDensity.current) { 48f * density }.toInt()
    val blank = MaterialTheme.colorScheme.surfaceContainer
    val mapView = rememberMapView(blank.toArgb())

    // The map stays covered until it is drawn, so it doesn't flash through its empty stages.
    var styled by remember { mutableStateOf(false) }
    var drawn by remember { mutableStateOf(false) }
    val cover by animateFloatAsState(if (drawn) 0f else 1f, tween(FADE_MS), label = "map cover")
    DisposableEffect(mapView) {
        val listener = MapView.OnDidFinishRenderingMapListener { fully -> if (fully && styled) drawn = true }
        mapView.addOnDidFinishRenderingMapListener(listener)
        onDispose { mapView.removeOnDidFinishRenderingMapListener(listener) }
    }
    LaunchedEffect(styled) {
        // On a slow or missing connection the route shows without waiting for every tile.
        if (styled) {
            delay(MAX_COVER_MS)
            drawn = true
        }
    }

    LaunchedEffect(mapView, route, dark, runColor, walkArgb) {
        mapView.getMapAsync { map ->
            map.uiSettings.isRotateGesturesEnabled = false
            map.uiSettings.isTiltGesturesEnabled = false
            map.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { style ->
                addRoute(style, route, runColor, walkArgb)
                addMark(style, mark())
                route.bounds?.let { map.moveCamera(CameraUpdateFactory.newLatLngBounds(it, padding)) }
                styled = true
            }
        }
    }

    LaunchedEffect(mapView, mark) {
        snapshotFlow(mark).collect { at ->
            mapView.getMapAsync { map -> map.style?.getSourceAs<GeoJsonSource>(MARK)?.setGeoJson(feature(at)) }
        }
    }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        if (cover > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(blank))
        MapZoomButtons(mapView, Modifier.align(Alignment.BottomEnd).padding(12.dp))
    }
}

/** The route as map features, ready to draw. */
class Route private constructor(
    val run: FeatureCollection,
    val walk: FeatureCollection,
    val ends: FeatureCollection,
    /** Null with fewer than two points: nothing to fit. */
    val bounds: LatLngBounds?,
) {
    companion object {
        fun of(points: List<TrackPoint>, segments: List<Segment>): Route {
            val typeOf = segments.associate { it.index to it.type }
            // One line per segment; each starts at the previous segment's last point so the route stays connected.
            val bySegment = points.groupBy { it.segmentIndex }.toSortedMap()
            var previousEnd: TrackPoint? = null
            val run = mutableListOf<Feature>()
            val walk = mutableListOf<Feature>()
            bySegment.forEach { (index, segmentPoints) ->
                val line = listOfNotNull(previousEnd) + segmentPoints
                previousEnd = segmentPoints.last()
                if (line.size < 2) return@forEach
                val feature = Feature.fromGeometry(
                    LineString.fromLngLats(line.map { Point.fromLngLat(it.position.lon, it.position.lat) }),
                )
                if (typeOf[index] == SegmentType.RUN) run += feature else walk += feature
            }
            val ends = if (points.isEmpty()) {
                emptyList()
            } else {
                listOf(end(points.first().position, "start"), end(points.last().position, "finish"))
            }
            return Route(
                run = FeatureCollection.fromFeatures(run),
                walk = FeatureCollection.fromFeatures(walk),
                ends = FeatureCollection.fromFeatures(ends),
                bounds = points.takeIf { it.size > 1 }?.let { all ->
                    LatLngBounds.Builder().includes(all.map { LatLng(it.position.lat, it.position.lon) }).build()
                },
            )
        }

        private fun end(at: LatLon, name: String): Feature =
            Feature.fromGeometry(Point.fromLngLat(at.lon, at.lat)).apply { addStringProperty("end", name) }
    }
}

private const val MARK = "route-mark"

private fun feature(at: LatLon?): FeatureCollection =
    FeatureCollection.fromFeatures(listOfNotNull(at?.let { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) }))

private fun addMark(style: Style, at: LatLon?) {
    style.addSource(GeoJsonSource(MARK, feature(at)))
    style.addLayer(
        CircleLayer(MARK, MARK).withProperties(
            PropertyFactory.circleRadius(7f),
            PropertyFactory.circleColor(Color.BLACK),
            PropertyFactory.circleStrokeColor(Color.WHITE),
            PropertyFactory.circleStrokeWidth(2.5f),
        ),
    )
}

private fun addRoute(style: Style, route: Route, runColor: Int, walkColor: Int) {
    style.addSource(GeoJsonSource("route-run", route.run))
    style.addSource(GeoJsonSource("route-walk", route.walk))
    style.addSource(GeoJsonSource("route-ends", route.ends))
    style.addLayer(
        LineLayer("route-walk", "route-walk").withProperties(
            PropertyFactory.lineColor(walkColor),
            PropertyFactory.lineWidth(6f),
            PropertyFactory.lineDasharray(arrayOf(0.8f, 1.4f)),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        ),
    )
    style.addLayer(
        LineLayer("route-run", "route-run").withProperties(
            PropertyFactory.lineColor(runColor),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    style.addLayer(
        CircleLayer("route-ends", "route-ends").withProperties(
            PropertyFactory.circleRadius(7f),
            PropertyFactory.circleColor(
                Expression.match(
                    Expression.get("end"),
                    Expression.color("#C62828".toColorInt()),
                    Expression.stop(
                        "start",
                        Expression.color("#2E7D32".toColorInt()),
                    ),
                ),
            ),
            PropertyFactory.circleStrokeColor(Color.WHITE),
            PropertyFactory.circleStrokeWidth(2.5f),
        ),
    )
}
