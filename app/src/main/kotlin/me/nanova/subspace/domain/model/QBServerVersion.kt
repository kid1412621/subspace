package me.nanova.subspace.domain.model

internal class QBServerVersion private constructor(val major: Int) {
    companion object {
        private const val MINIMUM_MAJOR = 4
        private const val MINIMUM_MINOR = 4
        const val MINIMUM = "$MINIMUM_MAJOR.$MINIMUM_MINOR.0"

        private val pattern = Regex(
            """v?(\d+)\.(\d+)\.(\d+)(?:\.\d+)?(?:-?((?:alpha|beta|rc)(?:[.-]?\d+)?))?(?:[+-][\w.+~-]+)?""",
            RegexOption.IGNORE_CASE,
        )

        fun requireSupported(version: String): QBServerVersion {
            val match = pattern.matchEntire(version.trim())
            val major = match?.groupValues?.get(1)?.toIntOrNull()
            val minor = match?.groupValues?.get(2)?.toIntOrNull()
            val patch = match?.groupValues?.get(3)?.toIntOrNull()
            require(major != null && minor != null && patch != null) {
                "Could not read the qBittorrent server version. Subspace requires qBittorrent $MINIMUM or later."
            }
            val prerelease = match.groupValues[4].isNotEmpty()
            val supported = when {
                major != MINIMUM_MAJOR -> major > MINIMUM_MAJOR
                minor != MINIMUM_MINOR -> minor > MINIMUM_MINOR
                else -> patch > 0 || !prerelease
            }
            require(supported) {
                "qBittorrent $version is unsupported. Subspace requires qBittorrent $MINIMUM or later."
            }
            return QBServerVersion(major)
        }
    }
}
