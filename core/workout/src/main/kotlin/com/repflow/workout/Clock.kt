package com.repflow.workout

/** Elapsed milliseconds from a monotonic clock. No wall-clock or platform dependency. */
fun interface Clock {
    fun nowMs(): Long
}
