package com.raj.aimoviestudio

/**
 * Platform-independent timeline model. All times are microseconds on one project clock.
 * Rendering is intentionally separate so timeline operations can be unit-tested.
 */
enum class TrackKind { VIDEO, AUDIO, VOICE, MUSIC, TEXT, SUBTITLE, EFFECT, OVERLAY }
enum class SegmentKind { VIDEO, AUDIO, VOICE, MUSIC, TEXT, SUBTITLE, EFFECT, FREEZE_FRAME }
enum class EffectType { BLUR, GAUSSIAN_BLUR, BRIGHTNESS, CONTRAST, SATURATION, GRAYSCALE, SEPIA, VIGNETTE }
enum class KeyframeProperty { POSITION_X, POSITION_Y, SCALE, ROTATION, OPACITY, VOLUME }

data class TimelineKeyframe(val timeUs: Long, val property: KeyframeProperty, val value: Float) {
    init { require(timeUs >= 0L); require(value.isFinite()) }
}

data class TimelineEffect(val id: String, val type: EffectType, val intensity: Float = 1f) {
    init { require(id.isNotBlank()); require(intensity in 0f..1f) }
}

data class TimelineTrack(
    val id: String,
    val name: String,
    val kind: TrackKind,
    val muted: Boolean = false,
    val locked: Boolean = false,
    val visible: Boolean = true
)

data class TimelineSegment(
    val id: String,
    val trackId: String,
    val kind: SegmentKind,
    val startUs: Long,
    val durationUs: Long,
    val sourceUri: String? = null,
    val sourceInUs: Long = 0L,
    val text: String = "",
    val effectName: String? = null,
    val freezeAtUs: Long? = null,
    val volume: Float = 1f,
    val speed: Float = 1f,
    val opacity: Float = 1f,
    val effects: List<TimelineEffect> = emptyList(),
    val keyframes: List<TimelineKeyframe> = emptyList()
) {
    val endUs: Long get() = startUs + durationUs

    /**
     * Returns a linearly interpolated keyframe value at segment-local time.
     * Before the first keyframe and after the last keyframe, the nearest
     * keyframe value is held. If no keyframe exists, the caller default wins.
     */
    fun valueAt(property: KeyframeProperty, timeUs: Long, defaultValue: Float): Float {
        require(timeUs >= 0L) { "Keyframe query time cannot be negative." }
        require(defaultValue.isFinite()) { "Default value must be finite." }
        val frames = keyframes.asSequence()
            .filter { it.property == property }
            .sortedBy { it.timeUs }
            .toList()
        if (frames.isEmpty()) return defaultValue
        if (timeUs <= frames.first().timeUs) return frames.first().value
        if (timeUs >= frames.last().timeUs) return frames.last().value
        val rightIndex = frames.indexOfFirst { it.timeUs >= timeUs }
        val left = frames[rightIndex - 1]
        val right = frames[rightIndex]
        if (timeUs == right.timeUs) return right.value
        val fraction = (timeUs - left.timeUs).toFloat() / (right.timeUs - left.timeUs).toFloat()
        return left.value + (right.value - left.value) * fraction
    }

    init {
        require(id.isNotBlank()) { "Segment ID cannot be blank." }
        require(trackId.isNotBlank()) { "Track ID cannot be blank." }
        require(startUs >= 0L) { "Segment start cannot be negative." }
        require(durationUs > 0L) { "Segment duration must be positive." }
        require(sourceInUs >= 0L) { "Source in-point cannot be negative." }
        require(volume in 0f..2f) { "Volume must be between 0 and 2." }
        require(speed in 0.25f..4f) { "Speed must be between 0.25x and 4x." }
        require(opacity in 0f..1f) { "Opacity must be between 0 and 1." }
        require(keyframes.all { it.timeUs <= durationUs }) { "Keyframes must be inside the segment." }
        require(effects.map { it.id }.distinct().size == effects.size) { "Effect IDs must be unique within a segment." }
        if (kind == SegmentKind.FREEZE_FRAME) require(freezeAtUs != null && freezeAtUs >= 0L)
    }
}

data class TimelineProject(
    val tracks: List<TimelineTrack> = emptyList(),
    val segments: List<TimelineSegment> = emptyList()
) {
    fun validate(): String? {
        if (tracks.map { it.id }.distinct().size != tracks.size) return "Track IDs must be unique."
        if (segments.map { it.id }.distinct().size != segments.size) return "Segment IDs must be unique."
        val trackIds = tracks.map { it.id }.toSet()
        if (segments.any { it.trackId !in trackIds }) return "Every segment must belong to an existing track."
        if (segments.any { it.startUs < 0 || it.durationUs <= 0 || it.endUs < it.startUs }) return "Invalid segment timing."
        if (segments.any { it.volume !in 0f..2f }) return "Invalid segment volume."
        if (segments.any { it.speed !in 0.25f..4f || it.opacity !in 0f..1f }) return "Invalid speed or opacity."
        if (segments.any { it.keyframes.any { frame -> frame.timeUs > it.durationUs } }) return "Keyframe outside segment duration."
        return null
    }

    fun split(segmentId: String, atProjectTimeUs: Long, rightId: String): TimelineProject {
        require(rightId.isNotBlank() && segments.none { it.id == rightId }) { "Right segment ID must be new." }
        val original = segments.firstOrNull { it.id == segmentId } ?: error("Segment not found.")
        require(atProjectTimeUs > original.startUs && atProjectTimeUs < original.endUs) {
            "Split point must be inside the segment."
        }
        val leftDuration = atProjectTimeUs - original.startUs
        val right = original.copy(
            id = rightId,
            startUs = atProjectTimeUs,
            durationUs = original.durationUs - leftDuration,
            sourceInUs = if (original.kind == SegmentKind.FREEZE_FRAME) original.sourceInUs else original.sourceInUs + (leftDuration * original.speed).toLong(),
            keyframes = original.keyframes.filter { it.timeUs >= leftDuration }.map { it.copy(timeUs = it.timeUs - leftDuration) }
        )
        val left = original.copy(
            durationUs = leftDuration,
            keyframes = original.keyframes.filter { it.timeUs <= leftDuration }
        )
        return copy(segments = segments.flatMap { if (it.id == segmentId) listOf(left, right) else listOf(it) })
    }

    fun trim(segmentId: String, newStartUs: Long, newEndUs: Long): TimelineProject {
        val old = segments.firstOrNull { it.id == segmentId } ?: error("Segment not found.")
        require(newStartUs >= old.startUs && newEndUs <= old.endUs && newEndUs > newStartUs) {
            "Trim range must be inside the original segment."
        }
        val shift = newStartUs - old.startUs
        return copy(segments = segments.map { segment ->
            if (segment.id != segmentId) segment else segment.copy(
                startUs = newStartUs,
                durationUs = newEndUs - newStartUs,
                sourceInUs = if (segment.kind == SegmentKind.FREEZE_FRAME) segment.sourceInUs else segment.sourceInUs + (shift * segment.speed).toLong(),
                keyframes = segment.keyframes.filter { it.timeUs in shift..(newEndUs - old.startUs) }
                    .map { it.copy(timeUs = it.timeUs - shift) }
            )
        })
    }

    fun move(segmentId: String, newTrackId: String, newStartUs: Long): TimelineProject {
        val target = tracks.firstOrNull { it.id == newTrackId } ?: error("Target track not found.")
        require(newStartUs >= 0L) { "Segment cannot move before project start." }
        require(!target.locked) { "Target track is locked." }
        require(segments.any { it.id == segmentId }) { "Segment not found." }
        return copy(segments = segments.map { if (it.id == segmentId) it.copy(trackId = newTrackId, startUs = newStartUs) else it })
    }

    fun delete(segmentId: String): TimelineProject {
        require(segments.any { it.id == segmentId }) { "Segment not found." }
        return copy(segments = segments.filterNot { it.id == segmentId })
    }

    fun addFreezeFrame(segmentId: String, atProjectTimeUs: Long, freezeDurationUs: Long, newId: String): TimelineProject {
        require(freezeDurationUs > 0L) { "Freeze duration must be positive." }
        require(newId.isNotBlank() && segments.none { it.id == newId }) { "Freeze frame ID must be new." }
        val source = segments.firstOrNull { it.id == segmentId } ?: error("Segment not found.")
        require(source.kind == SegmentKind.VIDEO) { "Freeze frame can only be created from a video segment." }
        require(atProjectTimeUs in source.startUs until source.endUs) { "Freeze point must be inside the video segment." }
        val sourceTime = source.sourceInUs + ((atProjectTimeUs - source.startUs) * source.speed).toLong()
        val freeze = TimelineSegment(
            id = newId, trackId = source.trackId, kind = SegmentKind.FREEZE_FRAME,
            startUs = atProjectTimeUs, durationUs = freezeDurationUs,
            sourceUri = source.sourceUri, sourceInUs = sourceTime, freezeAtUs = sourceTime
        )
        return copy(segments = segments + freeze)
    }

    fun withSpeed(segmentId: String, speed: Float): TimelineProject {
        require(speed in 0.25f..4f) { "Speed must be between 0.25x and 4x." }
        require(segments.any { it.id == segmentId }) { "Segment not found." }
        return copy(segments = segments.map { if (it.id == segmentId) it.copy(speed = speed) else it })
    }

    fun withOpacity(segmentId: String, opacity: Float): TimelineProject {
        require(opacity in 0f..1f) { "Opacity must be between 0 and 1." }
        require(segments.any { it.id == segmentId }) { "Segment not found." }
        return copy(segments = segments.map { if (it.id == segmentId) it.copy(opacity = opacity) else it })
    }

    fun addEffect(segmentId: String, effect: TimelineEffect): TimelineProject {
        require(segments.any { it.id == segmentId }) { "Segment not found." }
        require(segments.none { segment -> segment.effects.any { it.id == effect.id } }) {
            "Effect ID must be unique within the project."
        }
        return copy(segments = segments.map {
            if (it.id == segmentId) it.copy(effects = it.effects + effect) else it
        })
    }

    fun addKeyframe(segmentId: String, keyframe: TimelineKeyframe): TimelineProject {
        val target = segments.firstOrNull { it.id == segmentId } ?: error("Segment not found.")
        require(keyframe.timeUs <= target.durationUs) { "Keyframe must be inside segment duration." }
        val frames = target.keyframes.filterNot { it.timeUs == keyframe.timeUs && it.property == keyframe.property } + keyframe
        return copy(segments = segments.map {
            if (it.id == segmentId) it.copy(keyframes = frames.sortedBy { frame -> frame.timeUs }) else it
        })
    }

    fun withVolume(segmentId: String, volume: Float): TimelineProject {
        require(volume in 0f..2f) { "Volume must be between 0 and 2." }
        require(segments.any { it.id == segmentId }) { "Segment not found." }
        return copy(segments = segments.map { if (it.id == segmentId) it.copy(volume = volume) else it })
    }
}
