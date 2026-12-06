package io.github.ninock.pocketlauncher.core.look

/**
 * The typeface of the launcher's text, icon labels included (Settings › Icons & look › Font): the system's own
 * families only, so nothing is bundled (no font licences) and nothing is downloaded. The app maps each to the
 * platform's family of that name.
 */
enum class AppFont {
    /** The phone's own UI font, what the launcher always used. */
    SYSTEM,

    /** The system's plain sans-serif family. */
    SANS_SERIF,

    /** The system's serif family. */
    SERIF,

    /** The system's monospace family. */
    MONOSPACE,

    /** The system's condensed sans-serif family (`sans-serif-condensed`). */
    CONDENSED,
}
