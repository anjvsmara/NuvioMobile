// Adapted from luqmanfadlli/NuvioMobile-Enhanced, GPL-3.0, commit ce591d05ae3486dd5fef1cd750d29ebadb7dc690.
package com.nuvio.app.core.logging

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter

internal actual fun currentInAppLogTimestamp(): String {
    val formatter = NSDateFormatter()
    formatter.dateFormat = "HH:mm:ss.SSS"
    return formatter.stringFromDate(NSDate())
}
