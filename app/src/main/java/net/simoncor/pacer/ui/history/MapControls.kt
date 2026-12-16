package net.simoncor.pacer.ui.history

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.R
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapView

/**
 * A MapView that keeps its gestures: a scrolling page around it would otherwise take over a pinch as soon as the
 * fingers move vertically. Also remembers when it was last touched, so a following camera can back off.
 */
@SuppressLint("ViewConstructor")
class PacerMapView(context: Context) : MapView(context) {
    var lastTouchAt = 0L
        private set

    fun touched() {
        lastTouchAt = SystemClock.uptimeMillis()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        touched()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }
}

/** Zoom in and out buttons for the bottom-right corner of a map. */
@Composable
fun MapZoomButtons(mapView: PacerMapView, modifier: Modifier = Modifier) {
    fun zoom(by: Double) {
        mapView.touched()
        mapView.getMapAsync { it.animateCamera(CameraUpdateFactory.zoomBy(by), ZOOM_ANIMATION_MS) }
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalIconButton(onClick = { zoom(1.0) }) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.zoom_in))
        }
        FilledTonalIconButton(onClick = { zoom(-1.0) }) {
            Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.zoom_out))
        }
    }
}

private const val ZOOM_ANIMATION_MS = 250
