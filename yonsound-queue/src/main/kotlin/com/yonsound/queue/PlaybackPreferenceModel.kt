package com.yonsound.queue

import java.time.Instant
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.pow

/** A vote is local, short-lived and never placed in QueueContext or sent to a provider. */
internal data class SessionVote(
    val artist: String,
    val reward: Double,
    val timeMs: Long
)

/**
 * Sparse online logistic model, fitted locally at refill time. Positive listens come from
 * the existing chronological history. Live votes have a separate, faster forgetting curve:
 * skipping an artist tonight should not overwrite a month of favourite songs.
 *
 * Replaying a bounded snapshot rather than checkpointing a user model keeps training
 * deterministic, reflects history deletion and needs neither a new database nor a network.
 */
internal class PlaybackPreferenceModel(
    profile: UserTasteProfile,
    nowMs: Long,
    config: RerankConfig,
    votes: List<SessionVote>,
    zone: ZoneId
) {
    private val tracks = HashMap<String, Double>()
    private val artists = HashMap<String, Double>()
    private val dayparts = HashMap<String, Double>()
    private val session = HashMap<String, Double>()
    private val lastPlayed = HashMap<String, Long>()
    private val transitions = HashMap<String, MutableMap<String, Double>>()
    private val totals = HashMap<String, Double>()
    private val slot = QueueTimeSlot.fromHour(profile.currentHourOfDay)

    init {
        // A periodic flush is an update of the same listen, not another training sample.
        // A missing timestamp carries no time or transition information.
        val observations = LinkedHashMap<Pair<String, Long>, ListeningSignal>()
        for (event in profile.listeningSignals.takeLast(MAX_HISTORY)) {
            if (event.trackId.isBlank() || event.listenedMs <= 0 || event.timestampMs !in 0L..nowMs) continue
            val key = event.trackId to event.timestampMs
            if ((observations[key]?.listenedMs ?: 0L) < event.listenedMs) observations[key] = event
        }

        var previous: ListeningSignal? = null
        var priorArtist = ""
        for (event in observations.values) {
            val id = event.trackId
            val time = event.timestampMs
            if (time > 0) lastPlayed[id] = maxOf(time, lastPlayed[id] ?: 0L)
            val reward = listenReward(event.listenedMs, event.durationMs, config.completionRateThreshold)
            if (reward == null) {
                // A pause, interrupted stream, or unlabelled short session is not a dislike.
                previous = null
                continue
            }
            val key = knownArtist(event.artist)
            val age = if (time == 0L) 0L else nowMs - time
            val weight = .5.pow(age.toDouble() / HISTORY_HALF_LIFE)
            val matchesSlot = time > 0L && event.listenedMs >= config.fastSkipThresholdMs &&
                QueueTimeSlot.fromHour(Instant.ofEpochMilli(time).atZone(zone).hour) == slot

            // SGD on binary cross-entropy with soft labels and L2 shrinkage. Artist features
            // transfer to unseen tracks. The daypart head is local to the requested slot.
            val logit = tracks[id].orZero() + artists[key].orZero() +
                if (matchesSlot) dayparts[key].orZero() else 0.0
            val gradient = reward - sigmoid(logit)
            tracks.updateWeight(id, gradient, weight * 1.30)
            if (key.isNotEmpty()) {
                artists.updateWeight(key, gradient, weight * 1.45)
                if (matchesSlot) dayparts.updateWeight(key, gradient, weight * 1.15)
            }

            // Learn directed transitions only between nearby qualified listens. Do not link
            // a long idle gap or unrelated entries with missing timestamps.
            val prev = previous
            if (prev != null && prev.timestampMs > 0L && priorArtist.isNotEmpty() &&
                key.isNotEmpty() && priorArtist != key && time - prev.timestampMs in
                1L..(prev.listenedMs.coerceAtMost(1_200_000L) + 120_000L)
            ) {
                val row = transitions.getOrPut(priorArtist) { HashMap() }
                val mass = weight * reward
                row[key] = row[key].orZero() + mass
                totals[priorArtist] = totals[priorArtist].orZero() + mass
            }
            previous = event
            priorArtist = key
        }

        for ((index, vote) in votes.withIndex()) {
            val key = vote.artist
            if (key.isEmpty() || vote.timeMs > nowMs) continue
            val weight = .5.pow((nowMs - vote.timeMs).toDouble() / SESSION_HALF_LIFE) *
                .5.pow((votes.lastIndex - index) / 8.0)
            val gradient = vote.reward - sigmoid(session[key].orZero())
            session.updateWeight(key, gradient, weight * 2.4)
        }
    }

    private fun MutableMap<String, Double>.updateWeight(key: String, gradient: Double, rate: Double) {
        val old = this[key].orZero()
        this[key] = (old + rate * (gradient - .04 * old)).coerceIn(-3.0, 3.0)
    }

    fun score(id: String, artist: String, discovering: Boolean, reasons: MutableList<String>): Double {
        val slotWeight = dayparts[artist].orZero()
        val longTerm = tracks[id].orZero() + artists[artist].orZero() + slotWeight
        val live = session[artist].orZero()
        // These two time scales overlap: blend their logits, never add two credits for one listen.
        val blend = (kotlin.math.abs(live) / 1.3).coerceAtMost(.90)
        val reward = sigmoid(longTerm * (1.0 - blend) + live * blend)
        if (slotWeight > 0.0) reasons += "time_of_day_${slot.name.lowercase()}"
        if (longTerm != 0.0) reasons += "learned_preference"
        if (live != 0.0) reasons += "session_feedback"
        // Discovery limits familiar boosts but still respects an active rejection.
        return (reward - .5) * if (discovering && reward > .5) 24.0 else 84.0
    }

    fun lastPlayedMs(id: String) = lastPlayed[id]
    fun hasTransitions() = transitions.isNotEmpty()
    fun sessionArtists(): Set<String> = session.filterValues { kotlin.math.abs(it) >= .25 }.keys

    /** Smoothed conditional frequency. Re-evaluated after *every* pick, not just after the seed. */
    fun transitionBoost(from: String, to: String): Double {
        // A recent explicit rejection wins over this user's older transition pattern.
        if (session[to].orZero() < -.25) return 0.0
        val mass = transitions[from]?.get(to) ?: return 0.0
        val total = totals.getValue(from)
        return 20.0 * mass / (total + 2.0) * (mass / (mass + 1.0))
    }

    companion object {
        private const val MAX_HISTORY = 512
        private const val HISTORY_HALF_LIFE = 30.0 * 86_400_000.0
        private const val SESSION_HALF_LIFE = 20.0 * 60_000.0
        private fun Double?.orZero() = this ?: 0.0
        private fun sigmoid(value: Double) = 1.0 / (1.0 + exp(-value))

        fun knownArtist(artist: String): String = when (val key = QueueSafetyFilter.artistKey(artist)) {
            "unknown", "unknown artist", "youtube music", "artis tidak diketahui" -> ""
            else -> key
        }

        fun listenReward(listenedMs: Long, durationMs: Long, threshold: Double): Double? {
            if (listenedMs < 5_000L) return null
            val share = if (durationMs > 0) (listenedMs.toDouble() / durationMs).coerceAtMost(1.0) else 0.0
            return when {
                share >= threshold -> .75 + .25 * share
                share >= .60 -> .72
                listenedMs >= 45_000L -> .60
                else -> null
            }
        }
    }
}
