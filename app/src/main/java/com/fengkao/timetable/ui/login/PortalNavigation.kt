package com.fengkao.timetable.ui.login

import java.net.URI

private const val TEACHING_HOST = "zfjwxt.xyc.edu.cn"

/** The portal publishes HTTP links to a teaching service which also serves HTTPS. */
internal fun secureTeachingLink(url: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (!uri.scheme.equals("http", ignoreCase = true) ||
        !uri.host.equals(TEACHING_HOST, ignoreCase = true) ||
        uri.rawUserInfo != null || uri.port !in listOf(-1, 80)) return null
    return buildString {
        append("https://")
        append(TEACHING_HOST)
        append(uri.rawPath)
        uri.rawQuery?.let { append('?').append(it) }
        uri.rawFragment?.let { append('#').append(it) }
    }
}
