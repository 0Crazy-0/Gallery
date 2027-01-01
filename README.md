# Fossify Gallery (Fork)

<img alt="Logo" src="graphics/icon.webp" width="120" />

A personal fork of [Fossify Gallery](https://github.com/FossifyOrg/Gallery) that preserves Fossify Gallery's privacy-first, ad-free photo and video gallery experience.

## Screenshots

<div align="center">
<img alt="Folders view" src="graphics/folders_screenshot.png" width="23%">
<img alt="Media viewer" src="graphics/viewer_screenshot.png" width="23%">
<img alt="Spaces view" src="graphics/spaces_screenshot.png" width="23%">
<img alt="Quick preview" src="graphics/quick_preview_screenshot.png" width="23%">
</div>

## Download

Download the latest signed APK from [GitHub Releases](https://github.com/0Crazy-0/Gallery/releases/latest).

Available builds:
- **Universal** (`*-foss-release.apk`): Works on all supported devices.
- **Architecture-specific** (`arm64-v8a`, `x86`, `x86_64`): Smaller downloads for specific ABIs.

## Fork Features

### Spaces
Organize your gallery folders into separate views from a side navigation drawer:
- **Default & Custom Spaces**: Start from the built-in `Home` space and create custom spaces for different contexts.
- **Space Management**: Create, rename, reorder (drag and drop in edit mode), and delete spaces without touching your underlying folders or files.
- **Folder & Subfolder Selection**: Pick multiple folders per space, exclude specific subfolders, and restore excluded subfolders at any time.
- **Scoped Browsing & Transfers**: Filter folders and media views by the active space, and copy or move selected files and folders directly to a space's root.

### Encrypted Vault
Replaces legacy folder/album locking with an encrypted, private vault for photos and videos:
- **AES-GCM Encryption**: Encrypts files on-device with Tink `AES-GCM-HKDF` streaming and stores metadata in an encrypted index, decrypting thumbnails, photos, and videos in memory without disk caching.
- **Biometric, PIN & Recovery Access**: Supports biometric-first setup or a 4–6 digit PIN with throttled attempts, invalidated-biometric handling, and a 128-bit recovery code (copyable with automatic clipboard clearing and replaceable via regeneration).
- **Albums & File Operations**: Create empty albums, group subalbums, include subfolder media, pin/reorder albums, and copy, move, retrieve, or permanently delete items with conflict resolution (`Skip`, `Keep both`, `Overwrite`).
- **Locked Deposits**: Move files into the vault even while it is locked using an RSA public key; queued items are ingested automatically the next time you unlock.
- **Privacy & Crash Safety**: Locks automatically on screen-off, blocks screenshots and recents previews, clears gallery traces of imported items, journals transfers so interrupted moves recover on unlock, and offers to migrate previously locked albums.
- **Important**: Uninstalling the app or clearing its data permanently erases vault contents; even the recovery code cannot restore them.

### Redesigned Selection & Menus
A refreshed, animated Material UI across folder, media, search, and vault screens:
- **Morphing Selection Header**: Transforms the search bar into an animated selection pill with a sliding close tab, centered selection counter, action buttons, and a morphing search-to-back icon.
- **Floating Selection Action Bar**: Pill-shaped, scrollable bottom action bar for quick actions such as share, copy, move, delete, and add/remove from space.
- **Custom Overflow Popups & Outline Icons**: Animated themed card popups with sliding submenus and backdrop dimming across toolbars (including the editor, viewer, video player, and wallpaper screens), paired with refreshed outline icons and custom favorite stars.

### Media Preview, Gestures & Transitions
- **Long-Press Quick Preview**: Hold a thumbnail to open a zoomed preview with preserved aspect ratio, live video playback, animated GIF/WebP support, and vault compatibility.
- **Drag to Dismiss & Swipe to Share**: Interactively drag photos or videos in the gallery and vault viewers to shrink and morph them back into their grid thumbnails (revealing the previous screen behind on Android 11+), or swipe up to share.
- **Animated Navigation**: Smooth transitions when moving through nested folders, vault albums, and `Show all` views.

### Include Subfolders
View media from nested folders without navigating level by level:
- **Per-Folder Toggle**: Available in the view type dialog (`Include subfolders`) when direct subfolder grouping is enabled or already configured for a folder.
- **Clean Aggregation**: Merges media from subfolders into the parent folder view while deduplicating paths, avoiding double-counting, and skipping protected folders.

### Browsing State Memory
Resume where you left off with optional settings in **Settings**:
- **Remember last opened directory**: Restores the last opened directory, subfolder navigation path, and scroll position when reopening the app.
- **Remember directory when switching spaces**: Preserves each space's opened directory, subfolder path, and scroll position when switching between spaces.

### Performance & Refinements
- **Faster Loading & Smoother Space Switching**: Batches cached folder and MediaStore queries, shares path matchers across loads, caches compacted space folders, and skips redundant grid redraws to reduce stutter when switching spaces.
- **Folder & Reordering Improvements**: Shows accurate direct child counts and fallback thumbnails on empty parent folders, supports browsing into search results with subfolders, and keeps pinned items grouped first when reordering (both in the vault and regular folders).

## Base Features (from Fossify Gallery)

- **Photo & Video Editor**: Crop, resize, rotate, flip, draw, and apply filters locally.
- **Privacy First**: Strip EXIF metadata such as GPS coordinates and camera details; no ads and no unnecessary permissions.
- **App Security**: Protect the app, hidden items, excluded folders, or file deletion with PIN, pattern, or fingerprint.
- **Recycle Bin**: Recover deleted photos and videos easily.
- **Customization**: Material design with dynamic and custom themes, configurable UI, and customizable action buttons.
- **Settings Backup**: Export and import your app settings.
- **Broad Format Support**: JPEG, JPEG XL, PNG, MP4, MKV, RAW, SVG, GIF, AVIF, and more.

## Credits & Upstream

- Upstream project: https://github.com/FossifyOrg/Gallery
- More Fossify apps: https://www.fossify.org

## License

This project is licensed under the GNU General Public License v3.0
(`GPL-3.0-only`). See the [LICENSE](LICENSE) file for the full license text and
[NOTICE](NOTICE) for attribution and modification details.

This is a fork of [Fossify Gallery](https://github.com/FossifyOrg/Gallery);
modifications in this fork are © 2026–2027 0Crazy-0.
