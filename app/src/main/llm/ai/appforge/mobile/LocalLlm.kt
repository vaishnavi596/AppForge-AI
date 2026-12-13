package ai.appforge.mobile

import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig

/** Shell 2.2.0: the phone's own small AI (LiteRT-LM). The OTA core calls this by name (reflection), so an old shell
 *  without the engine simply reports "not available". One model stays loaded; each question gets a fresh conversation. */
object LocalLlm {
    private var engine: Engine? = null
    private var path = ""

    @JvmStatic @Synchronized
    fun ask(modelPath: String, prompt: String): String {
        if (engine == null || path != modelPath) {
            close()
            val e = Engine(EngineConfig(modelPath = modelPath))
            e.initialize()
            engine = e
            path = modelPath
        }
        val c = engine!!.createConversation()
        try {
            return c.sendMessage(prompt).toString()
        } finally {
            try { c.close() } catch (t: Throwable) { }
        }
    }

    @JvmStatic @Synchronized
    fun close() {
        try { engine?.close() } catch (t: Throwable) { }
        engine = null
        path = ""
    }
}
