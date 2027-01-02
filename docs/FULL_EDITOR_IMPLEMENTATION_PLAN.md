# Raj AI Movie Studio — Full Editor Implementation Plan

## Product direction
A mobile-first, dark, yellow-accented multitrack editor based on the supplied ClipCraft reference. The editor must provide real editing operations, an accurate preview, and an export pipeline that applies the same project state. AI Recap and Voice Dub are integrated tools, not separate demo screens.

## Core navigation
- Projects: create/open/rename/duplicate/delete projects; recent projects and aspect-ratio presets.
- Editor: preview monitor, project toolbar, timeline, track controls, contextual editing toolbar.
- Media: imported video, image, audio and generated assets.
- Tools: Recap, Voice Dub, subtitles, effects and project utilities.
- Me/Settings: language, storage, export defaults, voice availability and API configuration.

## Editor capabilities and acceptance criteria

### Timeline and media
- Multiple independently positioned tracks: video, overlay, audio, music, voice, text, subtitle and effects.
- Clip selection, drag-to-move, track reassignment, reorder, trim handles, split at playhead, duplicate, delete, undo and redo.
- Time ruler, playhead scrubbing, zoom in/out, snapping, track mute/solo/visibility/lock.
- No overlap restrictions on tracks that support compositing; deterministic layer order for video/overlay/text.
- Timeline state is the source of truth for preview and export.

### Visual editing
- Crop, fit/fill, scale, position, rotation, flip, opacity and aspect-ratio canvas.
- Filters and adjustable effects with intensity and effect ranges.
- Blur effects (whole frame, background, and region where supported).
- Transitions between adjacent visual clips.
- Keyframe animation for position, scale, rotation, opacity and effect intensity.
- Freeze frame: choose exact source frame, create still segment with editable duration.
- Speed controls, reverse where supported by the renderer, and frame-rate-aware playback.
- Text styling: font, size, color, outline, shadow, background, alignment, position and animation.

### Audio and voice
- Independent source audio, music, narration and dialogue tracks.
- Volume, mute, fade in/out, gain keyframes and waveform display.
- AI Voice Dub: source transcription, editable translated/adapted script, target language/voice selection, generated audio segments and subtitle alignment.
- Preserve original audio, replace it, or mix it with dubbed voice.
- Clear warning when a requested system TTS language/voice is unavailable.

### Captions and subtitles
- Generate captions from audio; edit text and cue timing.
- SRT import/export and Burmese Unicode support.
- Subtitle styling, safe-area placement, background/outline and per-cue animation.
- Subtitle cues remain editable timeline segments and are included in final render when enabled.

### AI Recap
- Analyze video scenes and source audio/transcript.
- Generate short, medium and long recap variants with editable script.
- User can regenerate selected paragraphs and choose narration language/style.
- AI outputs must be editable before voice generation and export.

### Export
- MP4 output, 9:16, 16:9 and 2:3 presets, resolution and frame-rate controls.
- Export must render all enabled tracks, effects, text, transitions, animation, audio and subtitles in project order.
- Progress, cancellation, error details and output destination.
- Validate output duration and audio/video presence.

## Engineering rules
- Use a stable project model with microsecond timeline positions.
- Separate editor state/model, preview rendering, AI services, media import, and export orchestration.
- Persist project metadata and asset references; do not rely on temporary cache paths for user media.
- Use deterministic unit tests for timeline math, split/trim, keyframe interpolation, subtitle timing and export planning.
- Add device tests for playback/export on Redmi K80 before calling the APK device-verified.
- Do not claim a feature is complete until its edit operation, preview behavior, export behavior and tests are implemented.

## Delivery phases
1. Project model and timeline operations: track/segment model, split, trim, move, delete, freeze-frame metadata, tests.
2. Editor shell and interaction: dark/yellow project screen, preview, time ruler, multitrack lane UI, selection and edit toolbar.
3. Preview/render parity: apply transform, text, blur/effects, animation and transitions consistently.
4. Audio, captions and AI workflow: voice dub, recap, editable SRT, independent audio tracks.
5. Export engine: compose project timeline into MP4, progress/cancel/error handling.
6. QA and APK: unit tests, lint, CI APK, install and real-device validation.

## Current implementation checkpoint
The first code increment adds a platform-independent timeline model with validation, split, trim, move, delete, freeze-frame metadata and volume operations, plus unit tests. These are foundational model operations; they are not yet a complete visual editor or renderer.
