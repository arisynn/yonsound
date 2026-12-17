package com.yonsound.engine.playback

/** Main-thread state for one queue anchor. Network changes can arrive before or after
 * the provider completes. A successful fetch, edit or cancellation disarms recovery.
 */
internal class RefillRecovery {
    private var validated = false
    private var interrupted = false
    private var failed = false
    private var eligible = false

    fun begin(isRecovery: Boolean) {
        eligible = !isRecovery
        interrupted = !validated
        failed = false
    }

    fun networkChanged(online: Boolean): Boolean {
        validated = online
        if (!online && !failed) interrupted = true
        return claimRetry()
    }

    fun finish(empty: Boolean): Boolean {
        failed = empty
        if (!empty) eligible = false
        return claimRetry()
    }

    fun cancel() {
        eligible = false
    }

    private fun claimRetry(): Boolean {
        if (!eligible || !interrupted || !validated || !failed) return false
        eligible = false
        return true
    }
}
