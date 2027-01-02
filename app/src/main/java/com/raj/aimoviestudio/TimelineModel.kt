package com.raj.aimoviestudio

/**
 * Platform-independent timeline model. All times are microseconds on a single project clock.
 * Media rendering is deliberately kept out of this model so edits can be validated and tested.
 */
enum class TrackKind { VIDEO, AUDIO, VOICE, MUSIC, TEXT, SUBTITLE, EFFECT, OVERLAY }
enum class SegmentKind { VIDEO, AUDIO, VOICE, MUSIC, TEXT, SUBTITLE, EFFECT, FREEZE_FRAME }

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
    val volume: Float = 1f
) {
    val endUs: Long get() = startUs + durationUs
    init {
        require(startUs >= 0L) { "Segment start cannot be negative." }
        require(durationUs > 0L) { "Segment duration must be positive." }
        require(sourceInUs >= 0L) { "Source in-point cannot be negative." }
        require(volume in 0f..2f) { "Volume must be between 0 and 2." }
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
            sourceInUs = if (original.kind == SegmentKind.FREEZE_FRAME) original.sourceInUs
                else original.sourceInUs + leftDuration
        )
        val left = original.copy(durationUs = leftDuration)
        return copy(segments = segments.flatMap { if (it.id == segmentId) listOf(left, right) else listOf(it) })
    }

    fun trim(segmentId: String, newStartUs: Long, newEndUs: Long): TimelineProject {
        val old = segments.firstOrNull { it.id == segmentId } ?: error("Segment not found.")
        require(newStartUs >= old.startUs && newEndUs <= old.endUs && newEndUs > newStartUs) {
            "Trim range must be inside the original segment."
        }
        val shift = newStartUs - old.startUs
        return copy(segments = segments.map {
            if (it.id != segmentId) it else it.copy(
                startUs = newStartUs,
                durationUs = newEndUs - newStartUs,
                sourceInUs = if (it.kind == SegmentKind.FREEZE_FRAME) it.sourceInUs else it.sourceInUs + shift
            )
        })
    }

    fun move(segmentId: String, newTrackId: String, newStartUs: Long): TimelineProject {
        require(tracks.any { it.id == newTrackId }) { "Target track not found." }
        require(newStartUs >= 0L) { "Segment cannot move before project start." }
        val segment = segments.firstOrNull { it.id == segmentId } ?: error("Segment not found.")
        require(tracks.first { it.id == newTrackId }.locked.not()) { "Target track is locked." }
        return copy(segments = segments.map {
            if (it.id == segmentId) it.copy(trackId = newTrackId, startUs = newStartUs) else it
        })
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
        val freeze = TimelineSegment(
            id = newId, trackId = source.trackId, kind = SegmentKind.FREEZE_FRAME,
            startUs = atProjectTimeUs, durationUs = freezeDurationUs,
            sourceUri = source.sourceUri, sourceInUs = source.sourceInUs + (atProjectTimeUs - source.startUs),
            freezeAtUs = source.sourceInUs + (atProjectTimeUs - source.startUs)
        )
        return copy(segments = segments + freeze)
    }

    fun withVolume(segmentId: String, volume: Float): TimelineProject {
        require(volume in 0f..2f) { "Volume must be between 0 and 2." }
        require(segments.any { it.id == segmentId }) { "Segment not found." }
        return copy(segments = segments.map { if (it.id == segmentId) it.copy(volume = volume) else it })
    }
}
