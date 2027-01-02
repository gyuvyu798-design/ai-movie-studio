package com.raj.aimoviestudio

import org.junit.Assert.*
import org.junit.Test

class TimelineModelTest {
    private val videoTrack = TimelineTrack("v1", "Video", TrackKind.VIDEO)
    private val audioTrack = TimelineTrack("a1", "Audio", TrackKind.AUDIO)
    private val clip = TimelineSegment("clip", "v1", SegmentKind.VIDEO, 0L, 10_000_000L, "content://video", 2_000_000L)
    private val project = TimelineProject(listOf(videoTrack, audioTrack), listOf(clip))

    @Test fun validatesTrackAndSegmentReferences() {
        assertNull(project.validate())
        assertNotNull(project.copy(segments = listOf(clip.copy(trackId = "missing"))).validate())
    }

    @Test fun splitKeepsSourceOffsetsContinuous() {
        val result = project.split("clip", 4_000_000L, "clip-right")
        val left = result.segments[0]
        val right = result.segments[1]
        assertEquals(4_000_000L, left.durationUs)
        assertEquals(4_000_000L, right.startUs)
        assertEquals(6_000_000L, right.durationUs)
        assertEquals(6_000_000L, right.sourceInUs)
    }

    @Test fun trimMovesSourceInPoint() {
        val result = project.trim("clip", 3_000_000L, 8_000_000L)
        assertEquals(5_000_000L, result.segments.single().sourceInUs)
        assertEquals(5_000_000L, result.segments.single().durationUs)
    }

    @Test fun moveChangesTrackAndProjectPosition() {
        val result = project.move("clip", "a1", 5_000_000L)
        assertEquals("a1", result.segments.single().trackId)
        assertEquals(5_000_000L, result.segments.single().startUs)
    }

    @Test fun lockedTrackRejectsMove() {
        val locked = project.copy(tracks = listOf(videoTrack, audioTrack.copy(locked = true)))
        try { locked.move("clip", "a1", 0L); fail("Expected locked track rejection") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun freezeFrameStoresExactSourceFrameAndDuration() {
        val result = project.addFreezeFrame("clip", 4_000_000L, 2_000_000L, "freeze")
        val freeze = result.segments.last()
        assertEquals(SegmentKind.FREEZE_FRAME, freeze.kind)
        assertEquals(6_000_000L, freeze.freezeAtUs)
        assertEquals(2_000_000L, freeze.durationUs)
    }

    @Test fun volumeIsBounded() {
        assertEquals(1.5f, project.withVolume("clip", 1.5f).segments.single().volume)
        try { project.withVolume("clip", 2.1f); fail("Expected invalid volume rejection") }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun speedAndOpacityAreStoredAndBounded() {
        val changed = project.withSpeed("clip", 2f).withOpacity("clip", 0.5f).segments.single()
        assertEquals(2f, changed.speed)
        assertEquals(0.5f, changed.opacity)
        try { project.withSpeed("clip", 5f); fail("Expected invalid speed rejection") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun effectCanBeAddedToSegment() {
        val result = project.addEffect("clip", TimelineEffect("blur-1", EffectType.GAUSSIAN_BLUR, 0.4f))
        assertEquals(EffectType.GAUSSIAN_BLUR, result.segments.single().effects.single().type)
    }

    @Test fun keyframesAreSortedAndSamePropertyTimeIsReplaced() {
        val result = project.addKeyframe("clip", TimelineKeyframe(8_000_000L, KeyframeProperty.SCALE, 1.5f))
            .addKeyframe("clip", TimelineKeyframe(2_000_000L, KeyframeProperty.OPACITY, 0.5f))
            .addKeyframe("clip", TimelineKeyframe(8_000_000L, KeyframeProperty.SCALE, 2f))
        val frames = result.segments.single().keyframes
        assertEquals(listOf(2_000_000L, 8_000_000L), frames.map { it.timeUs })
        assertEquals(2f, frames.last().value)
    }

    @Test fun keyframeBeyondSegmentIsRejected() {
        try {
            project.addKeyframe("clip", TimelineKeyframe(11_000_000L, KeyframeProperty.SCALE, 1f))
            fail("Expected keyframe range rejection")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun splitUsesPlaybackSpeedForRightSourceOffset() {
        val fast = project.withSpeed("clip", 2f)
        val result = fast.split("clip", 4_000_000L, "clip-right")
        assertEquals(10_000_000L, result.segments.last().sourceInUs)
    }

    @Test fun trimUsesPlaybackSpeedForSourceOffset() {
        val fast = project.withSpeed("clip", 2f)
        val result = fast.trim("clip", 3_000_000L, 8_000_000L)
        assertEquals(8_000_000L, result.segments.single().sourceInUs)
    }

    @Test fun freezeFrameUsesPlaybackSpeedForSourceFrame() {
        val fast = project.withSpeed("clip", 2f)
        val result = fast.addFreezeFrame("clip", 4_000_000L, 2_000_000L, "freeze")
        assertEquals(10_000_000L, result.segments.last().freezeAtUs)
    }

    @Test fun keyframeInterpolationUsesLinearValuesAndHoldsEndpoints() {
        val animated = clip.copy(keyframes = listOf(
            TimelineKeyframe(2_000_000L, KeyframeProperty.OPACITY, 0.2f),
            TimelineKeyframe(8_000_000L, KeyframeProperty.OPACITY, 0.8f)
        ))
        assertEquals(0.2f, animated.valueAt(KeyframeProperty.OPACITY, 0L, 1f), 0.0001f)
        assertEquals(0.5f, animated.valueAt(KeyframeProperty.OPACITY, 5_000_000L, 1f), 0.0001f)
        assertEquals(0.8f, animated.valueAt(KeyframeProperty.OPACITY, 10_000_000L, 1f), 0.0001f)
    }

    @Test fun keyframeInterpolationUsesDefaultWhenPropertyHasNoFrames() {
        assertEquals(1.25f, clip.valueAt(KeyframeProperty.SCALE, 3_000_000L, 1.25f), 0.0001f)
    }

}
