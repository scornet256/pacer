package net.simoncor.pacer.ui.history

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.R
import net.simoncor.pacer.ui.common.TileIconButton
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView

/**
 * A MapView that keeps its gestures: a scrolling page around it would otherwise take over a pinch as soon as the
 * fingers move vertically.
 */
@SuppressLint("ViewConstructor")
class PacerMapView(context: Context, options: MapLibreMapOptions) : MapView(context, options) {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }
}

/** Zoom in and out buttons for the bottom-right corner of a map. */
@Composable
fun MapZoomButtons(mapView: PacerMapView, modifier: Modifier = Modifier) {
    fun zoom(by: Double) {
        mapView.getMapAsync { it.animateCamera(CameraUpdateFactory.zoomBy(by), ZOOM_ANIMATION_MS) }
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TileIconButton(R.drawable.ic_line_plus, stringResource(R.string.zoom_in), { zoom(1.0) })
        TileIconButton(R.drawable.ic_line_minus, stringResource(R.string.zoom_out), { zoom(-1.0) })
    }
}

private const val ZOOM_ANIMATION_MS = 250
