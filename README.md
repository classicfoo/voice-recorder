# Recorder for Android
A dedicated voice inbox for Big Mac. Tap the recorder a second time to finish a recording. New recordings are saved in AAC/M4A format on the device, then individually queued for automatic delivery whenever a network is available. Recording works offline, including with the screen off through the microphone foreground service.

## Automatic delivery
No destination picker, share composer, or Send button. The private VPS transcribes the complete clip and receives its transcript as an independent prompt. Network-constrained persistent Android jobs retry temporary failures; the application retains the original. Long prompts are split and reassembled with stable identifiers before being accepted. Receipts distinguish queued, received/processing and completed, with elapsed time. Android battery management and connectivity may delay background tasks. Existing clips from earlier releases are not automatically submitted; previously queued sends continue as before. The UI shows a compact playback list with individual rename/delete options and settings for the existing service token. The overflow menu offers retry for failed sends and cleanup for completed recordings.

## Optional automatic titles
The existing title-service token is retained on upgrade. Optional automatic titles use the personal title service to transcribe the first three minutes of eligible recordings and generate a short title via Codex. Original recordings are retained on the device. Full transcription supports up to 4 hours / 128 MiB, chunking longer recordings; the prompt limit is 256,000 Unicode code points. Temporary transcription results are removed after retrieval.

## Build and install
All Android SDK/Gradle builds run on GitHub-hosted Actions. Tags of the form `v<versionName>-debug.N` publish the signed `app-debug.apk` to GitHub Releases; configure Obtainium with the repository URL. The persistent signing key is kept in a GitHub Actions secret, not in this repository.
