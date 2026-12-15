# ExtYomi Resolver

Optional Android module that resolves page links with **yt-dlp** and **gallery-dl**, and downloads
resolved videos with bundled FFmpeg. ExtYomi itself stays Apache-2.0 and contains no yt-dlp,
gallery-dl, Python or FFmpeg code; it only binds to this module's exported service.

- Package: `com.pepethecarton17.extyomi.resolver`
- Service: `com.pepethecarton17.extyomi.resolver.ResolverService`
- Action: `com.pepethecarton17.extyomi.resolver.RESOLVE`
- Protocol: `Messenger`; send `MSG_RESOLVE` (1) with the URL in the `url` extra and a
  `replyTo` messenger. The reply is `MSG_RESULT` (2) with a JSON string in the `json` extra:
  - Video: `{"status":"ok","url":"...","title":"...","ext":"mp4","duration":0,"headers":{...},"audio":[{"url":"...","lang":"Audio"}]}`
  - Gallery (images + optional music): `{"status":"ok","type":"gallery","title":"...","images":["..."],"audio":[{"url":"...","lang":"Audio"}]}`
  - Error: `{"status":"error","message":"..."}`.

  `audio` on a video is optional and is only sent when yt-dlp returns a video-only +
  audio-only pair; ExtYomi adds it as an external audio track.
- `thumbnail` is optional and carries a cover image URL for resolved videos and galleries.
- yt-dlp handles video pages. When yt-dlp rejects a URL (or only returns the music track of a
  photo slideshow), the module runs gallery-dl inside the same Python runtime (bundled as the
  `gallery_dl.pyz` asset) to extract image/audio galleries. Short links that gallery-dl reports
  as queue/redirect messages are followed once.
- Share/redirect links are also followed with a generic HTTP GET (crawler/browser user agent);
  gallery-dl is retried on the canonical URL, then OpenGraph `og:image`/`og:title` is used as a
  single-image fallback. Posts mixing image-carousel entries with videos are handled by running
  yt-dlp with `--ignore-no-formats-error`: entries without playable formats become gallery images
  from their thumbnail URL. Resolve never downloads media.
- `MSG_DOWNLOAD` (3) with the URL in `url` and an optional `ParcelFileDescriptor` in `fd`:
  downloads with yt-dlp + bundled FFmpeg (video+audio up to 720p, merged to MP4) into the module
  cache and copies the file into the descriptor; replies `{"status":"ok","ext":"mp4"}` or an
  error. ExtYomi then imports the file into its own downloads cache. Without `fd` (older clients)
  it keeps the legacy YTDLnis headless handoff.
- Build the bundle with the six pure-Python packages (`gallery-dl`, `requests`, `urllib3`,
  `certifi`, `charset_normalizer`, `idna`) plus a `__main__.py` calling `gallery_dl.main()`.
  Compiled `.pyd`/`.exe` files are removed so the same zip works on Android.
- Format selection for playback mirrors YTDLnis' in-app player (`-S res:720,+proto:m3u8`), so
  Meta links use their DASH video/audio pair instead of the progressive MP4 that returns HTTP
  500. Resolve only returns URLs; media is downloaded only by `MSG_DOWNLOAD`. Cookies from
  yt-dlp's session are forwarded in the `Cookie` header when the media host matches, which is
  required by TikTok's CDN.
- yt-dlp is refreshed automatically by the service when the installed version is missing or
  older than 30 days; failed updates retry every 6 h. The button in `ResolverActivity` forces
  an update immediately.

## Licensing

This module is **GPL-3.0** because it bundles and links
[youtubedl-android](https://github.com/yausername/youtubedl-android) and its FFmpeg package,
which are GPL-3.0, and bundles [gallery-dl](https://github.com/mikf/gallery-dl), which is
GPL-2.0. Do not copy this module's code or its dependencies into the Apache-2.0 ExtYomi app.

Build the APK with:

```bash
./gradlew :resolver:assembleRelease
```
