# Fossify Gallery (Fork)

<img alt="Logo" src="graphics/icon.webp" width="120" />

A personal fork of [Fossify Gallery](https://github.com/FossifyOrg/Gallery) that preserves Fossify Gallery's privacy-first, ad-free photo and video gallery experience.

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
- **Scoped Browsing**: Filter folders and media views by the active space.

### Include Subfolders
View media from nested folders without navigating level by level:
- **Per-Folder Toggle**: Available in the view type dialog (`Include subfolders`) when direct subfolder grouping is enabled or already configured for a folder.
- **Clean Aggregation**: Merges media from subfolders into the parent folder view while deduplicating paths and skipping protected folders.

### Browsing State Memory
Resume where you left off with optional settings in **Settings**:
- **Remember last opened directory**: Restores the last opened directory, subfolder navigation path, and scroll position when reopening the app.
- **Remember directory when switching spaces**: Preserves each space's opened directory, subfolder path, and scroll position when switching between spaces.

## Base Features (from Fossify Gallery)

- **Photo & Video Editor**: Crop, resize, rotate, flip, draw, and apply filters locally.
- **Privacy First**: Strip EXIF metadata such as GPS coordinates and camera details; no ads and no unnecessary permissions.
- **Security**: Lock specific photos, videos, or the entire app with PIN, pattern, or fingerprint.
- **Recycle Bin**: Recover deleted photos and videos easily.
- **Customization**: Material design with dynamic and custom themes, configurable UI, and customizable action buttons.
- **Settings Backup**: Export and import your app settings.
- **Broad Format Support**: JPEG, JPEG XL, PNG, MP4, MKV, RAW, SVG, GIF, AVIF, and more.

## Screenshots

<div align="center">
<img alt="Folders view" src="graphics/folders_screenshot.png" width="23%">
<img alt="Media viewer" src="graphics/viewer_screenshot.png" width="23%">
<img alt="Spaces view" src="graphics/spaces_screenshot.png" width="23%">
<img alt="Quick preview" src="graphics/quick_preview_screenshot.png" width="23%">
</div>

## Credits & Upstream

- Upstream project: https://github.com/FossifyOrg/Gallery
- More Fossify apps: https://www.fossify.org
