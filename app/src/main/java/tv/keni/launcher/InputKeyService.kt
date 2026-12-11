package tv.keni.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.KeyEvent
import android.widget.Toast

/**
 * Обрабатывает только физические кнопки пульта, которые раньше обслуживал
 * Google TV launcher. HOME/BACK/громкость не перехватываются.
 */
class InputKeyService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        when (event.keyCode) {
            KEY_TCL_NETFLIX -> { open("com.netflix.ninja"); return true }
            KEY_TCL_YOUTUBE -> { open("com.google.android.youtube.tv"); return true }
            KEY_TCL_PRIME -> { open("com.amazon.amazonvideo.livingroom"); return true }
            KEY_TCL_TV -> { open("com.tcl.tv"); return true }
            KEY_TV_INPUT, KEY_TCL_INPUT -> {
                try {
                    startActivity(Intent().setComponent(ComponentName(
                        "com.tcl.suspension", "com.tcl.suspension.ui.main.MainActivity"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    toast("Входы недоступны")
                }
                return true
            }
            KEY_VOICE -> {
                try {
                    startActivity(Intent(Intent.ACTION_ASSIST)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    toast("Голосовой поиск недоступен")
                }
                return true
            }
        }
        return false
    }

    private fun open(pkg: String) {
        try {
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: run {
                toast("Приложение не установлено")
                return
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (_: Exception) {
            toast("Не удалось открыть приложение")
        }
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    companion object {
        // TCL keycodes seen in docs/remote-app-buttons (TCL BeyondTV4)
        private const val KEY_TCL_NETFLIX = 4062
        private const val KEY_TCL_YOUTUBE = 4065
        private const val KEY_TCL_PRIME = 4099
        private const val KEY_TCL_TV = 4020
        private const val KEY_TV_INPUT = 178
        private const val KEY_TCL_INPUT = 452
        private const val KEY_VOICE = 231
    }
}
