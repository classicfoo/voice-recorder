# Recorder for Android
A privacy-conscious offline audio recorder. Saves AAC/M4A locally, supports recording with the screen off via a microphone foreground service, playback, rename, storage totals, selection, and confirmed deletion. Audio never goes to an AI or a recipient unless you enable automatic titling or explicitly share it.

## Sharing
Choose ChatGPT or your Dot. ChatGPT uses Android's standard file-sharing intent; compatible ChatGPT versions receive the files in a composer. For a Dot, audio attachments are unsupported by Dotmail: the app explicitly transcribes selected audio on the private VPS and shares the text, using a directly addressed mail draft if Dotmail is configured. The transcript is cached locally and removed from the server after retrieval. The user reviews and sends the draft. Full transcription supports up to 10 MiB and 20 minutes per file. The app cannot confirm receipt; it asks you to mark forwarded after completing the send. It never silently sends, and never automatically deletes originals.

## Automatic titles
Optional: enter an authorised title-service access token in Settings and enable automatic titles. The app uploads recordings up to 10 MiB over HTTPS to the configured personal title service, which transcribes up to the first three minutes and uses the bounded Codex CLI runner for a short title. Audio is deleted from the title service after processing; it stays on your device. The service uses a bounded queue and an app-specific bearer token. Unsent recordings remain local except for this opt-in naming process. No token or personal Dotmail address is embedded. If there is no service or it is offline, recording and manual titles still work. Titles and share status persist locally.

## Build and install
All Android SDK/Gradle builds run on GitHub-hosted Actions. Tags of the form `v<versionName>-debug.N` publish the signed `app-debug.apk` to GitHub Releases; configure Obtainium with the repository URL. The persistent signing key is kept in a GitHub Actions secret, not in this repository. See the release workflow for validation.
