package org.sodahub.sodam.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.sodam_ffi.SodaException

/**
 * 全局会话失效监视器：一旦冷启动校验或任意业务接口返回过期/未登录错误，
 * 由宿主统一清理本地 Cookie 并提示用户重新登录。
 */
internal object AuthSessionMonitor {
    private val expiredState = MutableStateFlow<String?>(null)
    val expiredFlow: StateFlow<String?> = expiredState

    fun reportIfAuthExpired(error: Throwable) {
        if (!error.isSessionExpiredError()) return
        val detail = when (error) {
            is SodaException.Auth -> error.reason
            is SodaException.Network -> error.reason
            is SodaException.Internal -> error.reason
            else -> error.message
        }?.trim().orEmpty()
        reportAuthExpired(detail)
    }

    fun reportAuthExpired(reason: String) {
        val text = reason.ifBlank { "登录态已过期或尚未登录，请重新登录" }
        DebugLogger.w("Auth", "检测到登录态失效事件: $text")
        expiredState.value = text
    }

    fun consume() {
        expiredState.value = null
    }
}

/** 被动识别常见服务端过期 / 未登录错误特征（1000016、7/need login、HTTP 401、缺 Cookie 等）。 */
internal fun Throwable.isSessionExpiredError(): Boolean {
    if (this is SodaException.Auth) return true
    val msg = when (this) {
        is SodaException.Network -> reason
        is SodaException.Internal -> reason
        else -> message
    }?.lowercase().orEmpty()
    return msg.contains("1000016") ||
        msg.contains("1000006") ||
        msg.contains("need login") ||
        msg.contains("not login") ||
        msg.contains("requires cookie") ||
        msg.contains("require cookie") ||
        msg.contains("status 401")
}

/** UniFFI 错误 → 用户可读文案。默认自动将鉴权失效事件上报给全局会话监视器。 */
internal fun SodaException.readable(notifyAuth: Boolean = true): String {
    if (notifyAuth) {
        AuthSessionMonitor.reportIfAuthExpired(this)
    }
    return when (this) {
        is SodaException.Auth -> reason
        is SodaException.Network -> reason
        is SodaException.Internal -> reason
    }
}
