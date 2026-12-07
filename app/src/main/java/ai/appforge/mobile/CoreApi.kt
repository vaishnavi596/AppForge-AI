package ai.appforge.mobile

import android.content.Intent

/** The only thing the frozen shell knows about the app inside. Changing this needs a new APK, so it stays tiny. */
interface CoreApi {
    fun start()
    fun onBack(): Boolean
    fun onResult(requestCode: Int, resultCode: Int, data: Intent?)
}
