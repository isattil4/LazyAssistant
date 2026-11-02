package satti.ibraheem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import satti.ibraheem.util.CompanionScriptConstants
import java.io.File

class CompanionScriptSyncTest {

    @Test
    fun verifyCompanionScriptSourcesAreSynchronized() {
        val rootScript = File("../lazy_assistant_server.py").takeIf { it.exists() }
            ?: File("lazy_assistant_server.py").takeIf { it.exists() }
            ?: File("../../lazy_assistant_server.py").takeIf { it.exists() }

        if (rootScript != null && rootScript.exists()) {
            val rootPy = rootScript.readText().trim()
            val embedded = CompanionScriptConstants.PYTHON_COMPANION_SCRIPT.trim()

            // Normalize docstrings from triple-single quotes to triple-double quotes
            val normalizedEmbedded = embedded.replace("'''", "\"\"\"")
            val normalizedRoot = rootPy.replace("'''", "\"\"\"")

            assertEquals(
                "lazy_assistant_server.py must stay synchronized with CompanionScriptConstants",
                normalizedRoot,
                normalizedEmbedded
            )
        } else {
            // Verify embedded script contains required features
            assertTrue(
                "Companion script must have Flask import",
                CompanionScriptConstants.PYTHON_COMPANION_SCRIPT.contains("from flask import Flask")
            )
            assertTrue(
                "Companion script must have VLC proxying",
                CompanionScriptConstants.PYTHON_COMPANION_SCRIPT.contains("DEFAULT_VLC_PORT = 8080")
            )
        }
    }
}
