package io.github.xefise.golsp.coverage.model

/** How a profiled line is shown in the editor. */
enum class GoLineStatus {
    FULL,
    PARTIAL,
    NONE,
    ;

    companion object {
        fun of(hits: Int, partial: Boolean): GoLineStatus = when {
            partial -> PARTIAL
            hits > 0 -> FULL
            else -> NONE
        }
    }
}
