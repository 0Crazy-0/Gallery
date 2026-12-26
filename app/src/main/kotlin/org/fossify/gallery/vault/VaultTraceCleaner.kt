package org.fossify.gallery.vault

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import com.bumptech.glide.Glide
import org.fossify.commons.extensions.getParentPath
import org.fossify.gallery.R
import org.fossify.gallery.activities.SplashActivity
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.dateTakensDB
import org.fossify.gallery.extensions.directoryDB
import org.fossify.gallery.extensions.favoritesDB
import org.fossify.gallery.extensions.mediaDB
import org.fossify.gallery.extensions.updateWidgets
import org.fossify.gallery.extensions.widgetsDB
import org.fossify.gallery.helpers.MyWidgetProvider

/** Wipes what the gallery itself remembers about what moved into the vault. */
internal class VaultTraceCleaner(private val context: Context) {

    fun forgetFile(path: String) {
        context.mediaDB.deleteMediumPath(path)
        context.favoritesDB.deleteFavoritePath(path)
        context.dateTakensDB.deleteDateTaken(path)

        // the folder gets a new row on the next scan, if it still has something to show
        val parent = path.getParentPath()
        if (context.directoryDB.getDirectoryThumbnail(parent) == path) {
            context.directoryDB.deleteDirPath(parent)
        }

        context.config.removeLastVideoPosition(path)
        context.config.removeAlbumCoversShowing(path)
        context.config.removeDeletedFoldersFromSpaces(listOf(path))
        disableShortcuts { it.equals(path, ignoreCase = true) }
        // the icon of a folder shortcut can be a picture of the file that just left
        redactShortcuts(pinnedShortcutIds { it.equals(parent, ignoreCase = true) }, label = null)
    }

    /** For a folder that was moved to the vault and has no photo or video left. */
    fun forgetFolder(path: String) {
        val isInside = { other: String ->
            other.equals(path, ignoreCase = true) || other.startsWith("$path/", ignoreCase = true)
        }

        context.directoryDB.deleteDirPath(path)
        val escaped = path
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        context.mediaDB.deleteMediaInDirectory(path, "$escaped/%")
        context.config.removeDeletedFoldersFromSpaces(listOf(path))
        context.config.removePathTraces(isInside)
        disableShortcuts(isInside)
        removeWidgets(isInside)
    }

    /** Has to be called off the main thread, once a transfer is over. */
    fun dropCachedPictures() {
        val glide = Glide.get(context)
        glide.clearDiskCache()
        Handler(Looper.getMainLooper()).post { glide.clearMemory() }
        context.updateWidgets()
    }

    private fun pinnedShortcutIds(matches: (String) -> Boolean): List<String> {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return emptyList()
        return manager.pinnedShortcuts.map { it.id }.filter(matches)
    }

    // a pinned shortcut can't be removed by the app, so it loses its name and picture before being disabled
    private fun disableShortcuts(matches: (String) -> Boolean) {
        val ids = pinnedShortcutIds(matches)
        if (ids.isEmpty()) {
            return
        }

        val unavailable = context.getString(R.string.vault_shortcut_unavailable)
        redactShortcuts(ids, unavailable)
        context.getSystemService(ShortcutManager::class.java).disableShortcuts(ids, unavailable)
    }

    private fun redactShortcuts(ids: List<String>, label: String?) {
        if (ids.isEmpty()) {
            return
        }

        val icon = Icon.createWithResource(context, R.mipmap.ic_launcher)
        val shortcuts = ids.map { id ->
            ShortcutInfo.Builder(context, id)
                .setIcon(icon)
                .apply { if (label != null) setShortLabel(label).setLongLabel(label) }
                .build()
        }

        context.getSystemService(ShortcutManager::class.java).updateShortcuts(shortcuts)
    }

    // an app can't take a widget off the home screen, so it is left blank and no longer tied to the folder
    private fun removeWidgets(matches: (String) -> Boolean) {
        val widgets = context.widgetsDB.getWidgets().filter { matches(it.folderPath) }
        if (widgets.isEmpty()) {
            return
        }

        val manager = AppWidgetManager.getInstance(context)
        widgets.forEach { widget ->
            val views = RemoteViews(context.packageName, R.layout.widget)
            MyWidgetProvider.blank(context, views, widget.widgetId, SplashActivity::class.java)
            synchronized(MyWidgetProvider.widgetUpdateLock) {
                context.widgetsDB.deleteWidgetId(widget.widgetId)
                manager.updateAppWidget(widget.widgetId, views)
            }
        }
    }
}
