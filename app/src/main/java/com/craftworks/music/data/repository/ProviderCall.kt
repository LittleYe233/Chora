package com.craftworks.music.data.repository

import android.util.Log
import kotlinx.coroutines.CancellationException

/**
 * Runs a provider call and turns recoverable failures into [fallback].
 *
 * Network and authentication errors are expected during normal use (server offline,
 * rate-limited login, expired token) and must not escape from a view-model coroutine:
 * an uncaught exception there kills the process. Cancellation is rethrown so coroutine
 * scoping keeps working.
 */
internal inline fun <T> providerCall(tag: String, fallback: T, block: () -> T): T =
    try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        Log.w(tag, "Provider call failed", error)
        fallback
    }
