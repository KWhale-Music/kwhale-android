package org.dueattendant149.kwhale.ui.components

import org.dueattendant149.kwhale.network.ApiException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Formats network/API exceptions into clean Russian user-facing copy without
 * leaking raw Java exception class names, DNS hostnames, or stack text.
 */
fun readableNetworkError(err: Throwable, fallback: String = "Ошибка сети"): String = when (err) {
    is ApiException -> err.message?.takeIf { it.isNotBlank() } ?: fallback
    is UnknownHostException -> "Нет связи с сервером"
    is ConnectException -> "Не удалось подключиться к серверу"
    is SocketTimeoutException -> "Сервер не отвечает"
    is SSLException -> "Ошибка защищённого соединения"
    is IOException -> "Нет связи с сервером"
    else -> fallback
}
