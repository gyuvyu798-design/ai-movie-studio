# Raj AI Movie Studio (Android starter)

This repository currently builds an installable Android prototype with:
- Android video picker and playback (Media3)
- Encrypted local Gemini API key preferences
- Gemini recap generation from user-provided scene notes/transcript
- Android text-to-speech playback

## Build
Run `gradle assembleDebug` with Android SDK and JDK 17, or use the **Build Android APK** GitHub Actions workflow. The APK is uploaded as a workflow artifact.

## Important scope
This is an initial working prototype, not the complete requested editor. It does not yet perform automatic visual scene analysis, automatic speech transcription, multilingual dubbing generation, subtitle alignment, a multi-track timeline, FFmpeg rendering, or final MP4 export. Those require additional implementation and device testing. Do not treat the current build as production-ready.
