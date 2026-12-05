package com.serifpersia.droidtablet.hid

import com.topjohnwu.superuser.Shell
import timber.log.Timber

object RootAccess {
    fun available(): Boolean = Shell.getShell().isRoot

    fun sePolicyCommand(): String? {
        if (!available()) return null

        return when {
            hasBinary("magiskpolicy") -> "magiskpolicy --live"
            hasBinary("ksud") -> "ksud sepolicy patch"
            else -> null
        }
    }

    private fun hasBinary(name: String): Boolean {
        val result = Shell.cmd("command -v $name").exec()
        Timber.d("root binary '%s' present: %s", name, result.code == 0)
        return result.code == 0
    }
}
