package net.simoncor.pacer.ui.history

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.domain.Countries

/** The flag of the country a run was in; nothing while that is not known, or when it was nowhere. */
@Composable
internal fun CountryFlag(code: String?) {
    if (code.isNullOrEmpty()) return
    Text(
        Countries.flag(code),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .padding(end = 6.dp)
            .clearAndSetSemantics { contentDescription = Countries.name(code) },
    )
}

/** The code of the country of [run]; for a run that was just saved it comes a moment later. */
@Composable
internal fun runCountry(run: RunEntity): String? {
    val app = LocalContext.current.applicationContext as PacerApplication
    val country by remember(run.id) { app.runs.country(run.id) }.collectAsStateWithLifecycle(run.country)
    return country
}
