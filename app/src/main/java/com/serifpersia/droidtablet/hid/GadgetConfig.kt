package com.serifpersia.droidtablet.hid

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class GadgetConfig(
    val gadgetFsPath: String,
    val detachExistingLinks: Boolean,
) : Parcelable
