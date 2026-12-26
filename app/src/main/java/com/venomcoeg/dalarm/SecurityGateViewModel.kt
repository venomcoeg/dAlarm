package com.venomcoeg.dalarm

import androidx.lifecycle.ViewModel

/**
 * Keeps the unlocked state across configuration changes, but not across process restarts.
 */
class SecurityGateViewModel : ViewModel() {
    var unlocked: Boolean = false
    var appLockUnlocked: Boolean = false
}
