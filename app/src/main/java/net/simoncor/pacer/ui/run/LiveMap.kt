package net.simoncor.pacer.ui.run

import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.ui.history.STYLE_DARK
import net.simoncor.pacer.ui.history.STYLE_LIGHT
import net.simoncor.pacer.ui.history.rememberMapView
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** The route so far, following your position. */
@Composable
fun LiveMap(route: List<LatLon>, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val color = MaterialTheme.colorScheme.primary.toArgb()
    val mapView = rememberMapView()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }

    LaunchedEffect(mapView, dark, color) {
        style = null
        mapView.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.setStyle(
                Style.Builder()
                    .fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)
                    .withSource(GeoJsonSource("live"))
                    .withSource(GeoJsonSource("here"))
                    .withLayer(
                        LineLayer("live", "live").withProperties(
                            PropertyFactory.lineColor(color),
                            PropertyFactory.lineWidth(5f),
                            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                        ),
                    )
                    .withLayer(
                        CircleLayer("here", "here").withProperties(
                            PropertyFactory.circleRadius(7f),
                            PropertyFactory.circleColor(color),
                            PropertyFactory.circleStrokeColor(Color.WHITE),
                            PropertyFactory.circleStrokeWidth(2.5f),
                        ),
                    ),
            ) { loaded ->
                map = m
                style = loaded
            }
        }
    }

    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val last = route.lastOrNull() ?: return@LaunchedEffect
        if (route.size >= 2) {
            s.getSourceAs<GeoJsonSource>("live")
                ?.setGeoJson(LineString.fromLngLats(route.map { Point.fromLngLat(it.lon, it.lat) }))
        }
        s.getSourceAs<GeoJsonSource>("here")?.setGeoJson(Point.fromLngLat(last.lon, last.lat))
        map?.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(last.lat, last.lon), 16.0), 800)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
