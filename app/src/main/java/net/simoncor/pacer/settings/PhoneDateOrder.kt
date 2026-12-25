package net.simoncor.pacer.settings

import android.text.format.DateFormat
import java.util.Locale
import net.simoncor.pacer.domain.DateOrder

/** How dates are written in the region this phone is set to. */
fun phoneDateOrder(): DateOrder = DateOrder.from(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMM"))
