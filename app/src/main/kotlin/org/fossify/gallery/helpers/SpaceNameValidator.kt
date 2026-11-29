package org.fossify.gallery.helpers

import org.fossify.gallery.models.Space
import java.text.BreakIterator

enum class SpaceNameValidationError {
    EMPTY,
    TOO_LONG,
    RESERVED_HOME,
    DUPLICATE
}

object SpaceNameValidator {
    fun countCharacters(text: String): Int {
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(text)
        var count = 0
        while (iterator.next() != BreakIterator.DONE) {
            count++
        }
        return count
    }

    fun validate(
        rawName: String,
        existingSpaces: List<Space>,
        excludeSpaceId: String? = null,
        reservedHomeName: String = "Home"
    ): SpaceNameValidationError? {
        val trimmed = rawName.trim()
        val isReservedHome = trimmed.equals("home", ignoreCase = true) ||
            trimmed.equals(reservedHomeName.trim(), ignoreCase = true)
        val hasDuplicate = existingSpaces.any {
            it.id != excludeSpaceId && it.name.trim().equals(trimmed, ignoreCase = true)
        }

        return when {
            trimmed.isEmpty() -> SpaceNameValidationError.EMPTY
            countCharacters(trimmed) > MAX_SPACE_NAME_LENGTH -> SpaceNameValidationError.TOO_LONG
            isReservedHome -> SpaceNameValidationError.RESERVED_HOME
            hasDuplicate -> SpaceNameValidationError.DUPLICATE
            else -> null
        }
    }
}
