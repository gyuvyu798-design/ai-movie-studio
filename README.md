# Raj AI Movie Studio

Android application for a hybrid movie-recap workflow, targeting modern Android phones.

## Implemented in the current branch
- Import one or multiple MP4/MKV/MOV clips through Android's document picker and play the first clip with Media3.
- Arrange an ordered clip list, move clips up/down, remove clips, and concatenate the sequence into a single MP4. The trim range applies to the first clip; subsequent clips are included in full.
- Store a user-supplied Gemini API key using AndroidX encrypted preferences.
- Use the Gemini 3.8 Flash model for API connection checks, visual scene analysis, audio transcription, and recap generation.
- Sample up to eight frames across an imported video and submit them as image inputs to Gemini for visual scene notes.
- Extract the source audio track and submit it to Gemini for Burmese or English transcription (inline audio request is limited to 13 MB extracted audio).
- Request a timestamped SRT draft from Gemini, review and edit cue text/timestamps in the app, and export the reviewed SRT independently of recap generation.
- Generate a Burmese or English recap from supplied notes or Gemini scene-analysis output.
- Read the recap using the Android TTS voice installed on the device.
- Export the recap voice as a WAV file and attach the generated WAV as a narration sequence for the next MP4 export; Media3 Composition mixes the narration with the source video's audio.
- Select a separate background-music audio file and include it as an additional audio sequence in MP4 composition.
- Adjust original-video, narration, and background-music levels independently from 0% to 150%.
- Set background-music fade-in and fade-out durations independently from 0 to 5 seconds (linear gain fades).
- Export reviewed transcript SRT cues after checking cue numbering, timestamp syntax and ranges, cue order, overlaps, and empty text; or export a separate recap SRT draft with estimated timings.
- Run automated JUnit regression tests for SRT validation and generation before packaging.
- Read the selected video's duration automatically and use it to prefill the trim end time.
- Validate trim start/end values against the actual first-clip duration before rendering.
- Trim a selected video interval and export MP4 using Media3 Transformer.
- Select a 9:16 (1080×1920) or 16:9 (1920×1080) output canvas with crop-to-fill.
- Adjust crop zoom to 100%, 125%, or 150% for the exported video.
- Mask the Gemini API key in the settings field, with an explicit show/hide control.
- Set a 30 or 60 fps maximum output frame rate; the exporter does not invent extra frames when source footage is lower frame rate.

## Known limitations — not yet complete
- Frame sampling is sparse visual analysis, not continuous scene understanding.
- Audio transcription and SRT timing depend on Gemini's audio understanding and timestamp estimates; they are not guaranteed word-level forced alignment and must be reviewed.
- Long audio tracks that exceed the inline request size limit need to be shortened before transcription.
- Narration begins at the start of the selected export interval and is not automatically aligned to individual dialogue.
- Music duration is read from the selected audio file and the music sequence is clipped to the shorter of the music or video duration; fade-out is scheduled at that clipped sequence end. If duration metadata cannot be read, the exporter falls back to the overall output duration.
- The current timeline supports sequential video clips, a generated narration overlay, and one background-music sequence. It is not yet a full multi-track editor and does not provide video crossfade transitions, keyframed effects, or waveform editing.
- Audio mixing, fade processing, output settings, and trim export still need real-device playback/export QA across supported source codecs, audio channel layouts, audio formats, TTS engines, and devices.
- A working CI build and passing unit tests/lint are not equivalent to device QA or a production release. Physical-device checks are still required for Media3 composition, source-codec compatibility, channel mixing, fade curves, TTS engine availability, and long exports.

## Build
Use JDK 17 and Android SDK platform 35. Run `gradle assembleDebug`, or use the **Build Android APK** GitHub Actions workflow. The workflow publishes a debug APK artifact after a successful build.

## API key
Enter your own Gemini API key in the app. Do not commit API keys to this repository. Encrypted local preferences reduce casual exposure but are not a substitute for a server-side secret-management design.
