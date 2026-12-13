package ai.appforge.mobile

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference

/** Shell 2.2.0: the phone's own small AI (MediaPipe LLM Inference, .task model files). The OTA core calls this by name
 *  (reflection), so an old shell without the engine simply reports "not available". One model stays loaded. */
object LocalLlm {
    private var llm: LlmInference? = null
    private var path = ""

    @JvmStatic @Synchronized
    fun ask(context: Context, modelPath: String, prompt: String): String {
        if (llm == null || path != modelPath) {
            close()
            val opts = LlmInference.LlmInferenceOptions.builder().setModelPath(modelPath).setMaxTokens(2048).build()
            llm = LlmInference.createFromOptions(context.applicationContext, opts)
            path = modelPath
        }
        return llm!!.generateResponse(prompt)
    }

    @JvmStatic @Synchronized
    fun close() {
        try { llm?.close() } catch (t: Throwable) { }
        llm = null
        path = ""
    }
}
