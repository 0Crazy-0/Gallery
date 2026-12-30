package org.fossify.gallery.helpers

import android.util.TypedValue
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.views.MyTextView
import org.fossify.gallery.R
import org.fossify.gallery.extensions.compactSpaceFolders
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.isPathInSpace
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.models.Space
import java.util.Locale
import java.util.UUID

/** Handles exporting and importing Spaces from settings backups with name-conflict prompts. */
object SpacesBackupHelper {
    fun importSpaces(
        activity: BaseSimpleActivity,
        spacesJson: String?,
        importedActiveSpaceId: String?,
        onComplete: () -> Unit
    ) {
        val parsedSpaces = parseSpaces(spacesJson)
        if (parsedSpaces == null) {
            applyImportedActiveSpace(activity, importedActiveSpaceId)
            onComplete()
            return
        }

        val sanitized = sanitizeSpaces(activity, parsedSpaces)
        val config = activity.config
        val conflicts = ArrayList<Space>()
        val idMapping = HashMap<String, String>()

        Config.withSpacesLock {
            val mergedSpaces = ArrayList(config.getSpaces())

            sanitized.forEach { imported ->
                val nameCollides = mergedSpaces.any {
                    it.name.trim().equals(imported.name, ignoreCase = true)
                }
                if (nameCollides) {
                    conflicts.add(imported)
                } else {
                    val idCollides = mergedSpaces.any { it.id == imported.id }
                    val spaceToAdd = if (idCollides) {
                        val newId = UUID.randomUUID().toString()
                        idMapping[imported.id] = newId
                        imported.copy(id = newId)
                    } else {
                        idMapping[imported.id] = imported.id
                        imported
                    }
                    mergedSpaces.add(spaceToAdd)
                }
            }

            config.saveSpaces(mergedSpaces)
        }

        if (conflicts.isEmpty()) {
            applyImportedActiveSpace(activity, resolveActiveSpaceId(importedActiveSpaceId, idMapping))
            onComplete()
        } else {
            activity.runOnUiThread {
                resolveNextConflict(
                    activity = activity,
                    conflicts = conflicts,
                    index = 0,
                    importedActiveSpaceId = importedActiveSpaceId,
                    idMapping = idMapping,
                    onComplete = onComplete
                )
            }
        }
    }

    private data class RawSpace(
        val id: String? = null,
        val name: String? = null,
        val folders: List<String?>? = null,
        val excludedFolders: List<String?>? = null,
        val files: List<String?>? = null,
        val excludedFiles: List<String?>? = null,
        val groupDirectSubfolders: Boolean? = null,
        val showAll: Boolean? = null
    )

    private fun parseSpaces(spacesJson: String?): List<RawSpace>? {
        if (spacesJson.isNullOrBlank()) {
            return null
        }

        return try {
            val listType = object : TypeToken<List<RawSpace?>>() {}.type
            Gson().fromJson<List<RawSpace?>>(spacesJson, listType)?.filterNotNull()
        } catch (ignored: Exception) {
            null
        }
    }

    private fun sanitizeSpaces(activity: BaseSimpleActivity, rawSpaces: List<RawSpace>): List<Space> {
        val reservedHome = activity.getString(R.string.space_home).trim()
        val seenNames = HashSet<String>()
        val result = ArrayList<Space>()

        rawSpaces.forEach { raw ->
            val rawName = raw.name.orEmpty()
            val rawFolders = raw.folders.orEmpty().filterNotNull()
            val trimmedName = rawName.trim()
            val lowerName = trimmedName.lowercase(Locale.getDefault())
            val isHome = trimmedName.equals("home", ignoreCase = true) ||
                trimmedName.equals(reservedHome, ignoreCase = true)
            val isValidLength = SpaceNameValidator.countCharacters(trimmedName) <= MAX_SPACE_NAME_LENGTH

            if (trimmedName.isNotEmpty() && !isHome && isValidLength && seenNames.add(lowerName)) {
                val cleanId = raw.id.orEmpty().ifBlank { UUID.randomUUID().toString() }
                val cleanExcluded = normalizePathList(raw.excludedFolders.orEmpty().filterNotNull())
                val cleanFolders = rawFolders.compactSpaceFolders(cleanExcluded)
                val cleanFiles = normalizePathList(raw.files.orEmpty().filterNotNull())
                val baseSpace = Space(
                    id = cleanId,
                    name = trimmedName,
                    folders = cleanFolders,
                    excludedFolders = cleanExcluded.ifEmpty { null }
                )
                val cleanExcludedFiles = normalizePathList(raw.excludedFiles.orEmpty().filterNotNull())
                    .filter { it.getParentPath().isPathInSpace(baseSpace) }
                    .toCollection(ArrayList())
                result.add(
                    baseSpace.copy(
                        files = cleanFiles.ifEmpty { null },
                        excludedFiles = cleanExcludedFiles.ifEmpty { null },
                        groupDirectSubfolders = raw.groupDirectSubfolders ?: false,
                        showAll = raw.showAll ?: false
                    )
                )
            }
        }

        return result
    }

    private fun normalizePathList(paths: List<String>): ArrayList<String> {
        return paths.map { it.normalizeSpacePath() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.getDefault()) }
            .toCollection(ArrayList())
    }

    private fun resolveNextConflict(
        activity: BaseSimpleActivity,
        conflicts: List<Space>,
        index: Int,
        importedActiveSpaceId: String?,
        idMapping: MutableMap<String, String>,
        onComplete: () -> Unit
    ) {
        if (index >= conflicts.size || activity.isDestroyed || activity.isFinishing) {
            applyImportedActiveSpace(activity, resolveActiveSpaceId(importedActiveSpaceId, idMapping))
            onComplete()
            return
        }

        val conflict = conflicts[index]
        val message = String.format(
            activity.getString(R.string.space_import_conflict_message),
            conflict.name
        )
        val padding = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val messageView = MyTextView(activity).apply {
            text = message
            setTextColor(activity.getProperTextColor())
            setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                activity.resources.getDimension(org.fossify.commons.R.dimen.bigger_text_size)
            )
            setPadding(padding, padding, padding, 0)
        }

        var handled = false
        val advance = {
            resolveNextConflict(
                activity = activity,
                conflicts = conflicts,
                index = index + 1,
                importedActiveSpaceId = importedActiveSpaceId,
                idMapping = idMapping,
                onComplete = onComplete
            )
        }
        val skipConflict = {
            keepExistingSpace(activity, conflict, idMapping)
            advance()
        }
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.space_import_replace) { _, _ ->
                handled = true
                replaceExistingSpace(activity, conflict, importedActiveSpaceId, idMapping)
                advance()
            }
            .setNegativeButton(R.string.space_import_skip) { _, _ ->
                handled = true
                skipConflict()
            }
            .setOnCancelListener {
                if (!handled) {
                    skipConflict()
                }
            }
            .apply {
                activity.setupDialogStuff(
                    view = messageView,
                    dialog = this,
                    titleId = R.string.space_import_conflict_title
                )
            }
    }

    private fun replaceExistingSpace(
        activity: BaseSimpleActivity,
        imported: Space,
        importedActiveSpaceId: String?,
        idMapping: MutableMap<String, String>
    ) {
        val config = activity.config
        Config.withSpacesLock {
            val spaces = config.getSpaces()
            val existingIndex = spaces.indexOfFirst {
                it.name.trim().equals(imported.name, ignoreCase = true)
            }
            if (existingIndex == -1) {
                return
            }

            val existing = spaces[existingIndex]
            val isReplacedActive = config.activeSpaceId == existing.id
            val finalId = if (isReplacedActive && importedActiveSpaceId == null) {
                existing.id
            } else {
                imported.id
            }

            val idTakenByOther = spaces.any { it.id == finalId && it !== existing }
            val safeId = if (idTakenByOther) existing.id else finalId
            spaces[existingIndex] = imported.copy(id = safeId)
            config.saveSpaces(spaces)
            config.removeSpaceBrowsingState(existing.id)
            if (safeId != existing.id) {
                config.removeSpaceBrowsingState(safeId)
            }
            if (isReplacedActive) {
                config.activeSpaceId = safeId
            }
            idMapping[imported.id] = safeId
        }
    }

    private fun keepExistingSpace(
        activity: BaseSimpleActivity,
        imported: Space,
        idMapping: MutableMap<String, String>
    ) {
        val existing = activity.config.getSpaces().firstOrNull {
            it.name.trim().equals(imported.name, ignoreCase = true)
        } ?: return

        idMapping[imported.id] = existing.id
    }

    private fun resolveActiveSpaceId(
        importedActiveSpaceId: String?,
        idMapping: Map<String, String>
    ): String? {
        return importedActiveSpaceId?.let { idMapping[it] ?: it }
    }

    private fun applyImportedActiveSpace(activity: BaseSimpleActivity, activeSpaceId: String?) {
        if (activeSpaceId == null) {
            return
        }

        val config = activity.config
        if (activeSpaceId.isEmpty()) {
            config.activeSpaceId = ""
        } else if (config.getSpaces().any { it.id == activeSpaceId }) {
            config.activeSpaceId = activeSpaceId
        }
    }
}
