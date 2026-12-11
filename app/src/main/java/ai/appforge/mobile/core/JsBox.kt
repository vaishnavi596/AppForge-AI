package ai.appforge.mobile.core

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 2.41.0: small JavaScript that the AI writes for a long calculation runs HERE on the phone, with no network and no files,
 *  for at most 5 seconds. The printed result (console.log) is the real number, not the AI's guess. Call from a background thread. */
object JsBox {
    class Out { val sb = StringBuilder(); @JavascriptInterface fun log(s: String) { synchronized(sb) { if (sb.length < 4000) sb.append(s).append('\n') } } }

    @SuppressLint("SetJavaScriptEnabled")
    fun run(ctx: Context, code: String, timeoutMs: Long = 5000L): String {
        val out = Out()
        val done = CountDownLatch(1)
        var web: WebView? = null
        val main = Handler(Looper.getMainLooper())
        main.post {
            try {
                val w = WebView(ctx.applicationContext)
                web = w
                w.settings.javaScriptEnabled = true
                w.settings.blockNetworkLoads = true
                w.settings.allowFileAccess = false
                w.settings.allowContentAccess = false
                w.addJavascriptInterface(out, "box")
                val wrapped = "(function(){var console={log:function(){box.log(Array.prototype.map.call(arguments,function(a){return typeof a==='object'?JSON.stringify(a):String(a)}).join(' '))}};" +
                    "try{" + code + "\n}catch(e){box.log('गड़बड़ी: '+e.message)}})();'ok'"
                w.evaluateJavascript(wrapped) { done.countDown() }
            } catch (t: Throwable) { out.log("नहीं चला: " + t.javaClass.simpleName); done.countDown() }
        }
        val finished = done.await(timeoutMs, TimeUnit.MILLISECONDS)
        main.post { try { web?.destroy() } catch (t: Throwable) { } }
        val text = synchronized(out.sb) { out.sb.toString().trim() }
        return if (!finished) (text + "\n⏱ 5 सेकंड में पूरा नहीं हुआ").trim() else text.ifBlank { "(कुछ नहीं छपा)" }
    }
}
