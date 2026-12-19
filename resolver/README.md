# ExtYomi Resolver

Optional Android module that resolves page links with **yt-dlp** and **gallery-dl**, and downloads
resolved videos with bundled FFmpeg. ExtYomi itself stays Apache-2.0 and contains no yt-dlp,
gallery-dl, Python or FFmpeg code; it only binds to this module's exported service.

- Package: `com.pepethecarton17.extyomi.resolver`
- Service: `com.pepethecarton17.extyomi.resolver.ResolverService`
- Action: `com.pepethecarton17.extyomi.resolver.RESOLVE`
- Protocol: `Messenger`; send `MSG_RESOLVE` (1) with the URL in the `url` extra and a
  `replyTo` messenger. The reply is `MSG_RESULT` (2) with a JSON string in the `json` extra:
  - Video: `{"status":"ok","url":"...","title":"...","ext":"mp4","duration":0,"headers":{...},"audio":[{"url":"...","lang":"Audio"}]}` (optional `thumbnail` and `qualities`).
  - Multi-video playlist: `{"status":"ok","type":"playlist","title":"...","items":[ITEM,...]}` where each `ITEM` has the video fields without `status` (`url`, `title`, `ext`, `duration`, optional `headers`/`thumbnail`/`audio`/`qualities`). The first item's `url`, `ext`, `headers`, `audio`, `thumbnail` and `qualities` are also copied to the playlist root for older clients.
  - Gallery: `{"status":"ok","type":"gallery","title":"...","images":["..."],"videos":[ITEM,...],"audio":[{"url":"...","lang":"Audio"}],"thumbnail":"..."}`. `images` is always present; `videos` (ITEM objects, same shape as playlist items) and `audio` are optional.
  - Error: `{"status":"error","message":"..."}`.

  `audio` on a video is optional and is only sent when yt-dlp returns a video-only +
  audio-only pair; ExtYomi adds it as an external audio track. `qualities` is optional and only
  sent when more than one quality is available.
- `thumbnail` is optional and carries a cover image URL for resolved videos and galleries.
- yt-dlp handles video pages. All JSON objects emitted by `--dump-json` are parsed: multiple
  per-entry objects and playlist objects with an `entries` array both flatten into video items,
  producing a playlist response when there is more than one video and the single-video response
  when there is one. When yt-dlp rejects a URL (or only returns the music track of a photo
  slideshow), the module runs gallery-dl inside the same Python runtime (bundled as the
  `gallery_dl.pyz` asset) to extract image/audio galleries. Short links that gallery-dl reports
  as queue/redirect messages are followed once.
- X/Twitter (x.com and twitter.com, including www/mobile subdomains) gets extra fallbacks: if the
  first yt-dlp attempt fails (age-restricted/sensitive/auth/no video), it is retried with
  `--extractor-args twitter:api=syndication` using the same cookies and cancellation. If that also
  fails, the module queries the public embed metadata endpoint `api.vxtwitter.com` for the status
  id, which still exposes media of many age-restricted/sensitive posts (and never downloads
  media). When yt-dlp succeeds with videos, the same metadata check detects mixed image+video
  posts and returns a gallery with `images` plus the yt-dlp videos as `videos` ITEMs; if the
  metadata endpoint is unavailable, gallery-dl is used as the merge fallback. If no images are
  found, the yt-dlp single/playlist result is returned unchanged.
- Share/redirect links are also followed with a generic HTTP GET (crawler/browser user agent);
  gallery-dl is retried on the canonical URL, then OpenGraph `og:image`/`og:title` is used as a
  single-image fallback. Posts mixing image-carousel entries with videos are handled by running
  yt-dlp with `--ignore-no-formats-error`: entries without playable formats become gallery images
  from their thumbnail URL while video entries are kept as gallery `videos`. Gallery results with
  videos but no images return the single-video/playlist shape instead of a gallery. Resolve never
  downloads media.
- `MSG_DOWNLOAD` (3) with the URL in `url` and an optional `ParcelFileDescriptor` in `fd`:
  downloads with yt-dlp + bundled FFmpeg (video+audio up to 720p, merged to MP4) into the module
  cache and copies the file into the descriptor; replies `{"status":"ok","ext":"mp4"}` or an
  error. For X/Twitter links that yt-dlp rejects (age-restricted/sensitive posts), it downloads
  the direct video URL from the same public embed metadata used by resolve, and retries with
  `twitter:api=syndication` if that metadata has no video. ExtYomi then imports the file into its
  own downloads cache. Without `fd` (older clients) it keeps the legacy YTDLnis headless handoff.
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
