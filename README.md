# Gospel Library for Light Phone III

An offline-first scripture, hymn, and General Conference reader built specifically for the Light Phone III (`com.setholson.gospellibrary`, v1.9.2) using the official Light SDK.

## What It Can Do
- **Complete Offline Standard Works & Study Library** — Read the Old Testament, New Testament, Book of Mormon, Doctrine & Covenants, Pearl of Great Price, Come, Follow Me, General Handbook, Hymns, and recent General Conference talks with **numbered paragraphs** — all without needing cellular data or Wi-Fi.
- **Hymn Sheet Music Viewer** — Switch seamlessly between lyrics and crisp monochrome sheet music with **Reflow**, **Paper**, **2× Zoom**, and **Pan** controls.
- **Parallel Editions & Languages** — Switch scripture editions (such as KJV) and languages right from the reader top bar.
- **Paged & Scroll Reading + Optional Brightness Wheel Controls** — Choose between Paged and Scroll modes. Turn on **Wheel Controls** in Settings to silently turn pages with the brightness wheel (click = next page, double-click = previous page) in Paged mode, or glide smoothly by turning the wheel in Scroll & Sheet Music modes.
- **Full-Screen Mode + 1-Tap Quick HUD** — Read distraction-free edge-to-edge, then tap once anywhere to check progress percentage, page count, battery, font size, wheel toggle, bookmark, and settings without leaving full screen.
- **Press-and-Hold Dictionary, Bookmarks & Notes** — Press and hold any word while reading to look up its definition or attach underlined study notes and bookmarks.
- **Fast Filtered Offline Search** — Search across All, Book of Mormon, New Testament, Old Testament, D&C, or General Conference with Direct and Related result tabs.
- **USB Dashboard Backup (`tool-manager-provider`)** — Plug into your computer and use the Light Dashboard to export and restore your bookmarks, highlights, and study notes.

## Privacy & Permissions
- `android.permission.INTERNET` — Used only when you explicitly request new General Conference talks or optional content updates. Bundled scriptures, search, notes, and hymns work 100% offline.

## Building & Testing
```bash
./gradlew -DlightSdk.toolOnly=true :tool:lightSdkValidateDependencies :tool:testDebugUnitTest :tool:lintRelease :tool:assembleRelease
```

## Support
If this tool is helpful to you, you can support ongoing development on [Ko-fi](https://ko-fi.com/seth205189).
