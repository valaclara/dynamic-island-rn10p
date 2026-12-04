package com.custom.dynamicisland

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class IslandAccessibilityService : AccessibilityService() {

    companion object {
        var instance: IslandAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        IslandBus.listener?.onOverlayLayerChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        IslandBus.listener?.onOverlayLayerChanged()
    }
}
