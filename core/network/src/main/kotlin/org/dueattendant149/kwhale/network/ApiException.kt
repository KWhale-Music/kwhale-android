package org.dueattendant149.kwhale.network

import org.dueattendant149.kwhale.network.model.Problem
import java.io.IOException

class ApiException(
    val statusCode: Int,
    val problem: Problem?,
    message: String,
    val responseTime: String? = null,
) : IOException(message) {
    val code: String? get() = problem?.code
    val fields: Map<String, String> get() = problem?.fields.orEmpty()
    val instance: String? get() = problem?.instance
    val isUnauthorized: Boolean get() = statusCode == 401
    val isForbidden: Boolean get() = statusCode == 403
    val isNotFound: Boolean get() = statusCode == 404
    val isRateLimited: Boolean get() = statusCode == 429
    val isServiceUnavailable: Boolean get() = statusCode == 503
}
