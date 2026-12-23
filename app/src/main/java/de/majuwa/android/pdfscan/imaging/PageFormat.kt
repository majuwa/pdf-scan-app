package de.majuwa.android.pdfscan.imaging

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Paper size of a page. The orientation is decided per page, so only the two side lengths matter. */
@Serializable
sealed interface PageFormat {
    val shortMm: Double
    val longMm: Double

    @Serializable
    @SerialName("a4")
    data object A4 : PageFormat {
        override val shortMm = 210.0
        override val longMm = 297.0
    }

    @Serializable
    @SerialName("a5")
    data object A5 : PageFormat {
        override val shortMm = 148.0
        override val longMm = 210.0
    }

    @Serializable
    @SerialName("letter")
    data object Letter : PageFormat {
        override val shortMm = 215.9
        override val longMm = 279.4
    }

    /** A size entered by the user; both sides must be within [SIDES_MM]. */
    @Serializable
    @SerialName("custom")
    data class Custom(
        val widthMm: Double,
        val heightMm: Double,
    ) : PageFormat {
        init {
            require(widthMm in SIDES_MM && heightMm in SIDES_MM) { "Page side out of range" }
        }

        override val shortMm: Double get() = minOf(widthMm, heightMm)
        override val longMm: Double get() = maxOf(widthMm, heightMm)
    }

    companion object {
        val SIDES_MM = 50.0..500.0

        /** The custom format, or null when a side is missing or out of range. */
        fun customOrNull(
            widthMm: Double?,
            heightMm: Double?,
        ): Custom? {
            val width = widthMm?.takeIf { it in SIDES_MM } ?: return null
            val height = heightMm?.takeIf { it in SIDES_MM } ?: return null
            return Custom(width, height)
        }
    }
}
