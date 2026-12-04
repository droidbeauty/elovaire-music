# Elovaire Privacy Policy

**Effective date:** November 30, 2026
**Last updated:** December 3, 2026

This policy describes how Elovaire (`elovaire.music.droidbeauty.app`), provided by Droid Beauty, handles information. Elovaire does not require an account and has no advertising, analytics, tracking SDKs, or app-operated cloud service.

## Information used on your device

Elovaire reads audio and media metadata, artwork, and lyrics from media and folders you grant it access to. It keeps a local library index, playlists and smart-playlist rules, favorites, play counts, recent items, playback state, search history, settings, caches, and temporary files in app storage. It may also process audio routes and device capabilities needed for playback. File tags, artwork, or lyrics are changed only after you request an edit and Android grants the required write access.

Elovaire does not upload audio files, full file paths, playlists, search history, or diagnostics to its public metadata providers or to a Droid Beauty server.

## Installation verification

Elovaire checks the signing certificate of its own installation locally. The standalone release also asks Android whether one specifically identified app-modification tool package is visible in the current Android user profile. This is a narrow package check, not a scan of all installed apps. A disabled tool can still be detected while it remains installed. The check does not read other apps' files, collect device identifiers, or send an app inventory or the result to Droid Beauty. Android may limit package visibility, so a tool that is hidden, renamed, or installed in another profile may not be detected.

An installation that does not match the authorized signing identity is blocked. If the identified tool is detected, remove it and reopen Elovaire to try again. A temporary failure to verify the installation is shown separately. No account or internet connection is required for these local checks.

## Optional public metadata services

When **Online services** is enabled, Elovaire can make these feature requests:

- **LRCLIB:** track title, artist, album, and duration to look up lyrics. The separate **Online lyrics** setting must also be enabled.
- **YouTube Music:** artist name to look up an artist image. If found, the app downloads the returned image URL from a Google or YouTube image CDN; that CDN receives the image request and ordinary connection information such as your IP address and request time.
- **MusicBrainz, Wikidata, and Wikipedia:** artist name and public provider identifiers to look up artist releases, genres, and descriptions.
- **Google Books and Open Library:** an available ISBN, or otherwise the audiobook title and author, to look up a description when you open an audiobook detail that has no embedded description.

These requests go directly from the app to the named provider over HTTPS. Providers receive the request data and ordinary connection information such as your IP address and request time; their own privacy policies and retention practices apply. The app does not send your audio files, NAS credentials, network-source addresses, or listening history to these providers. Turning **Online services** off prevents new public metadata requests. Results already stored in local caches may remain until their normal cleanup or until you clear app data.

## Network music sources

You can configure an SMB or HTTPS WebDAV source. Elovaire connects to the server and path you enter to browse and play its files. The configured server receives the requests, account name, and authentication needed for that connection; credentials are not sent to the public metadata providers. Saved passwords are encrypted with AES-GCM using Android Keystore keys. Hardware-backed key storage depends on device support. SMB traffic requires signing; SMB3 encryption is negotiated when the server supports it. SMB2 traffic is signed but is not encrypted. WebDAV uses HTTPS with Android's normal certificate and hostname validation.

## GitHub updates

The updater checks public releases and may download an APK and checksum after a manual request or a scheduled foreground check. This is separate from **Online services**. GitHub receives normal connection information such as your IP address and request time, plus the Elovaire app version in its User-Agent. Elovaire checks the release and asset path, checksum, package name, version, and platform-verified signing certificate lineage before it asks Android to install an update. Installation requires your approval and Elovaire's Android unknown-app installation permission. The checksum is downloaded from the same GitHub release channel and detects transfer mismatch; it is not an independent publisher signature.

## Backups and exports

Android backup and device transfer are allowlisted to portable app settings and a portable user-data file. That user-data file may include playlist names and song references, smart-playlist rules, favorites, play counts, and recent song references. The app backup excludes audio files, search history, folder grants, NAS/WebDAV source details and credentials, caches, diagnostics, temporary staged audio, update files, and operation journals. Android and the device backup provider control whether backup or transfer is enabled, its protection, and retention.

If you export a playlist, the contents are saved or shared through the destination you choose. Do not share an export unless you are comfortable sharing its playlist contents.

## Retention and deletion

Provider results and artwork may be cached locally for app features. App data remains until you remove it through an app feature, clear Elovaire's data in Android settings, or uninstall. App cleanup removes temporary staged audio and update files when they are no longer needed. Clearing app data or uninstalling does not delete your music files or undo metadata, artwork, or lyrics you chose to write into them. Android backup providers may retain copies under their own policies.

## Permissions and security

Depending on features you use, Android may grant media access, selected-folder access, local-network access, USB host access, playback notifications, and permission to install GitHub updates. Elovaire uses scoped media and document access, app-private storage, authenticated encryption for saved network passwords, bounded downloads and caches, and transactional media edits. No storage or transmission method can be guaranteed absolutely secure.

## Your choices

You can turn off **Online services** and **Online lyrics**, remove network sources, revoke media or folder access in Android settings, clear local app data, decline an update installation, or uninstall Elovaire. Because Droid Beauty does not receive app data on its own server, it generally cannot identify or retrieve information stored only on your device.

## Children, changes, and contact

Elovaire has no account or targeted advertising and does not knowingly solicit personal information from children. This policy may change when app data practices change. The current policy is available in the project repository.

**Developer:** Droid Beauty
**Privacy contact:** [droidbeautycontact@gmail.com](mailto:droidbeautycontact@gmail.com)  
**Project repository:** [github.com/droidbeauty/elovaire-music](https://github.com/droidbeauty/elovaire-music)

Please do not include music files, lyrics, local file paths, or other sensitive content in a public issue.
