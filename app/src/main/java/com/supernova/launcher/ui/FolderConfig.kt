package com.supernova.launcher.ui

import com.supernova.launcher.data.SettingEnumSerializer

// How an opened folder presents: the classic anchored window card, or a
// full-screen immersive sheet over a dimmed scrim.
@kotlinx.serialization.Serializable(with = FolderMode.Names::class)
enum class FolderMode {
    WINDOW,
    IMMERSIVE;

    // Its name in the store and in a backup, read back leniently.
    object Names : SettingEnumSerializer<FolderMode>("FolderMode", entries, WINDOW)

    companion object {
        fun fromName(name: String): FolderMode = Names.parse(name)
    }
}

// How folder content moves when it overflows: vertical scrolling or
// horizontal paging.
@kotlinx.serialization.Serializable(with = FolderScroll.Names::class)
enum class FolderScroll {
    VERTICAL,
    HORIZONTAL;

    // Its name in the store and in a backup, read back leniently.
    object Names : SettingEnumSerializer<FolderScroll>("FolderScroll", entries, HORIZONTAL)

    companion object {
        fun fromName(name: String): FolderScroll = Names.parse(name)
    }
}

// Named looks for the parent card while a nested folder is open. Custom is
// whatever the four sliders currently hold that does not match a named look.
enum class NestedFolderMotion {
    FLAT,
    SOFT,
    BALANCED,
    DRAMATIC,
    CUSTOM;

    data class Values(val zoom: Int, val dim: Int, val tilt: Int, val blur: Int)

    fun valuesOrNull(): Values? = when (this) {
        FLAT -> Values(0, 0, 0, 0)
        SOFT -> Values(6, 20, 0, 0)
        BALANCED -> Values(10, 30, 10, 4)
        DRAMATIC -> Values(16, 45, 18, 10)
        CUSTOM -> null
    }

    companion object {
        fun matching(zoom: Int, dim: Int, tilt: Int, blur: Int): NestedFolderMotion =
            entries.firstOrNull { look ->
                look.valuesOrNull()?.let {
                    it.zoom == zoom && it.dim == dim && it.tilt == tilt && it.blur == blur
                } == true
            } ?: CUSTOM
    }
}
