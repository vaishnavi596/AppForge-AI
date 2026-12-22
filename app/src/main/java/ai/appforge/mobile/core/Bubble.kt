package ai.appforge.mobile.core

/** 2.64.0: how a long pasted text looks in the chat (a strip with its size and first lines, opened on a tap). */
object Bubble {
    fun isLongPaste(text: String): Boolean = text.length > 1500 || text.lines().size > 25
    fun pasteTitle(text: String): String = "📄 चिपकाया पाठ • " + text.length + " अक्षर, " + text.lines().size + " लाइनें"
    fun preview(text: String): String = text.lines().filter { it.isNotBlank() }.take(2).joinToString("\n") { it.trim().take(90) }

    /** 2.70.0: answers the app marked as unsure or corrected. */
    fun guessFlagged(text: String): Boolean = Regex("भरोसा: कम|⚠ अनजाँचे नाम|⚠ ऐप की अपनी गिनती|✂ ऐप ने|\\(⚠ अनपढ़ा\\)").containsMatchIn(text)
}
