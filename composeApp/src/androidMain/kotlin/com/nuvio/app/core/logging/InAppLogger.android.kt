// Adapted from luqmanfadlli/NuvioMobile-Enhanced, GPL-3.0, commit ce591d05ae3486dd5fef1cd750d29ebadb7dc690.
package com.nuvio.app.core.logging

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal actual fun currentInAppLogTimestamp(): String =
    SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
