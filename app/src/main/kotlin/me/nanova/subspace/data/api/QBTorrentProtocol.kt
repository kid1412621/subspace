package me.nanova.subspace.data.api

import me.nanova.subspace.domain.model.QBServerVersion

internal enum class QBTorrentProtocol(
    val stoppedFilter: String,
    val startAction: String,
    val stopAction: String,
) {
    V4(stoppedFilter = "paused", startAction = "resume", stopAction = "pause"),
    V5(stoppedFilter = "stopped", startAction = "start", stopAction = "stop");

    companion object {
        fun fromServerVersion(version: String): QBTorrentProtocol =
            if (QBServerVersion.requireSupported(version).major == 4) V4 else V5
    }
}
