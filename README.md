# Raj AI Movie Studio

Android application for a hybrid movie-recap workflow, targeting modern Android phones.

## Implemented in the current branch
- Import MP4/MKV/MOV through Android's document picker and play with Media3.
- Store a user-supplied Gemini API key using AndroidX encrypted preferences.
- Sample up to eight frames across an imported video and submit them as image inputs to Gemini for visual scene notes.
- Generate a Burmese or English recap from supplied notes or Gemini scene-analysis output.
- Read the recap using the Android TTS voice installed on the device.
- Export a draft SRT file (estimated timings only).
- Trim a selected video interval and export MP4 using Media3 Transformer.
- Select a 9:16 (1080×1920) or 16:9 (1920×1080) output canvas with crop-to-fill.
- Set a 30 or 60 fps maximum output frame rate; the exporter does not invent extra frames when source footage is lower frame rate.

## Known limitations — not yet complete
- Frame sampling is sparse visual analysis, not continuous scene understanding.
- No soundtrack transcription, diarization, or translation of spoken dialogue yet.
- SRT timing is estimated from text length and is not aligned to original speech or video timestamps.
- Android TTS reads the recap but does not create a replacement voice track mixed into the movie.
- No soundtrack transcription, speech diarization, translation, or subtitle timing aligned to speech yet.
- Android TTS reads the recap but does not create a replacement voice track mixed into the movie.
- No multi-track editing timeline, transitions, creative effects, keyframed zoom, or music mixing yet.
- Output settings and trim export need real-device playback/export QA across supported source codecs and devices.
- A working CI build is not equivalent to device QA or a production release.

## Build
Use JDK 17 and Android SDK platform 35. Run `gradle assembleDebug`, or use the **Build Android APK** GitHub Actions workflow. The workflow publishes a debug APK artifact after a successful build.

## API key
Enter your own Gemini API key in the app. Do not commit API keys to this repository. Encrypted local preferences reduce casual exposure but are not a substitute for a server-side secret-management design.
