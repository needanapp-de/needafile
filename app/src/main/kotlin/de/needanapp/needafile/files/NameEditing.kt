package de.needanapp.needafile.files

import java.text.Normalizer
import java.util.Locale

/** A name in its [base] and its [extension] with the dot; folders and dot files have no extension. */
data class NameParts(val base: String, val extension: String) {
    val full get() = base + extension

    companion object {
        fun of(name: String, isFolder: Boolean): NameParts {
            val dot = name.lastIndexOf('.')
            return if (isFolder || dot <= 0) NameParts(name, "") else NameParts(name.substring(0, dot), name.substring(dot))
        }

        /** [typed] as an extension with its dot, whether or not the dot was typed as well; empty for none. */
        fun extensionOf(typed: String): String = typed.trim().trimStart('.').let { if (it.isEmpty()) "" else ".$it" }
    }
}

/** What tidying up a name can do; they can be combined, except for the two cases. */
enum class NameCleanUp {
    COUNTER, UMLAUTS, SPACES, LOWER_CASE, UPPER_CASE;

    /** The ones on after this one was tapped while [on] were. */
    fun toggledIn(on: Set<NameCleanUp>): Set<NameCleanUp> = when (this) {
        in on -> on - this
        LOWER_CASE -> on - UPPER_CASE + this
        UPPER_CASE -> on - LOWER_CASE + this
        else -> on + this
    }

    private fun applyTo(base: String): String = when (this) {
        COUNTER -> base.replace(COPY_COUNTER, "").ifBlank { base }
        // accents may be letters of their own, as in names from a Mac
        UMLAUTS -> Normalizer.normalize(base, Normalizer.Form.NFC).map { TRANSCRIBED[it] ?: it.toString() }.joinToString("")
        SPACES -> base.trim().replace(SPACE_RUN, "_")
        LOWER_CASE -> base.lowercase(Locale.ROOT)
        UPPER_CASE -> base.uppercase(Locale.ROOT)
    }

    companion object {
        /** [base], the name without its extension, tidied up by all of [cleanUps]. */
        fun apply(base: String, cleanUps: Set<NameCleanUp>): String = entries.filter { it in cleanUps }.fold(base) { name, cleanUp -> cleanUp.applyTo(name) }

        /** The number a copy gets, e.g. " (1)"; a year in brackets is part of the name. */
        private val COPY_COUNTER = Regex("""(\s*\(\d{1,3}\))+\s*$""")
        private val SPACE_RUN = Regex("""\s+""")
        private val TRANSCRIBED = mapOf('ä' to "ae", 'ö' to "oe", 'ü' to "ue", 'Ä' to "Ae", 'Ö' to "Oe", 'Ü' to "Ue", 'ß' to "ss", 'ẞ' to "SS")
    }
}

/** [text] put into a name, with its separators as [inserted], and where the cursor goes. */
data class NameInsertion(val text: String, val inserted: String, val cursor: Int)

/** Puts [piece] into [text] at [position], set apart by an underscore from what it would touch otherwise. */
fun insertIntoName(text: String, piece: String, position: Int): NameInsertion {
    val at = position.coerceIn(0, text.length)
    fun needsSeparator(neighbor: Char?) = neighbor != null && neighbor !in SEPARATORS
    val inserted = (if (needsSeparator(text.getOrNull(at - 1))) "_" else "") + piece + (if (needsSeparator(text.getOrNull(at))) "_" else "")
    return NameInsertion(text.substring(0, at) + inserted + text.substring(at), inserted, at + inserted.length)
}

/** The first number from 1 on, with two digits, for which [isFree] accepts the name; the last one tried if none does. */
fun freeNumber(isFree: (String) -> Boolean): String {
    val numbers = (1..MAX_NUMBER).asSequence().map { "%02d".format(Locale.ROOT, it) }
    return numbers.firstOrNull(isFree) ?: "$MAX_NUMBER"
}

private const val SEPARATORS = " _-."
private const val MAX_NUMBER = 99
