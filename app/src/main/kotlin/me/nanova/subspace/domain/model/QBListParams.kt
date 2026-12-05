package me.nanova.subspace.domain.model

data class QBListParams(
    val filter: String = "all",
    val category: String? = null,
    val tag: String? = null,
    val sort: String? = null,
    val reverse: Boolean = false,
    val hashes: String? = null,
) {
    fun hasFiltered(): Boolean {
        return this.filter != "all" || this.category != null || this.tag != null || this.hashes != null
    }

    fun hasSorted(): Boolean {
        return this.sort != null
    }
}

enum class FilterState {
    all,
    active,
    downloading,
    seeding,
    completed,
    paused,
    stalled,
    errored,
}
