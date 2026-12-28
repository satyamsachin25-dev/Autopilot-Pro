package com.autopilot.pro.core.privilege

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader

enum class PrivilegeMode {
    ROOT_MAGISK,
    SHIZUKU,
    STANDARD
}

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

object PrivilegeManager {

    @Volatile
    var currentMode: PrivilegeMode = PrivilegeMode.STANDARD
        private set

    /**
     * Detects available privilege level in priority order:
     * 1. Root (Magisk / KernelSU / LDPlayer su)
     * 2. Shizuku (Non-root ADB-level bridge)
     * 3. Standard Android sandbox
     */
    suspend fun detectPrivilegeMode(): PrivilegeMode = withContext(Dispatchers.IO) {
        if (checkRootAccess()) {
            currentMode = PrivilegeMode.ROOT_MAGISK
            return@withContext currentMode
        }
        if (checkShizukuAccess()) {
            currentMode = PrivilegeMode.SHIZUKU
            return@withContext currentMode
        }
        currentMode = PrivilegeMode.STANDARD
        return@withContext currentMode
    }

    private fun checkRootAccess(): Boolean {
        return try {
            val result = execInternal("id", useSu = true)
            result.isSuccess && result.stdout.contains("uid=0")
        } catch (_: Exception) {
            false
        }
    }

    private fun checkShizukuAccess(): Boolean {
        return try {
            val shizukuClass = Class.forName("rikka.shizuku.Shizuku")
            val pingBinder = shizukuClass.getMethod("pingBinder").invoke(null) as? Boolean ?: false
            if (!pingBinder) return false
            val checkPerm = shizukuClass.getMethod("checkSelfPermission").invoke(null) as? Int
            checkPerm == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Unified shell command executor using highest available privilege.
     */
    suspend fun executeCommand(command: String): ShellResult = withContext(Dispatchers.IO) {
        when (currentMode) {
            PrivilegeMode.ROOT_MAGISK -> execInternal(command, useSu = true)
            PrivilegeMode.SHIZUKU -> execViaShizuku(command)
            PrivilegeMode.STANDARD -> execInternal(command, useSu = false)
        }
    }

    private fun execInternal(command: String, useSu: Boolean): ShellResult {
        var process: Process? = null
        return try {
            process = Runtime.getRuntime().exec(if (useSu) "su" else "sh")
            DataOutputStream(process.outputStream).use { os ->
                os.writeBytes("$command\n")
                os.writeBytes("exit\n")
                os.flush()
            }
            val stdout = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText().trim() }
            val stderr = BufferedReader(InputStreamReader(process.errorStream)).use { it.readText().trim() }
            val code = process.waitFor()
            ShellResult(code, stdout, stderr)
        } catch (e: Exception) {
            ShellResult(-1, "", e.message ?: "Shell execution failed")
        } finally {
            process?.destroy()
        }
    }

    private fun execViaShizuku(command: String): ShellResult {
        return try {
            val shizukuClass = Class.forName("rikka.shizuku.Shizuku")
            val newProcessMethod = shizukuClass.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            newProcessMethod.isAccessible = true
            val process = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null
            ) as Process
            val stdout = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText().trim() }
            val stderr = BufferedReader(InputStreamReader(process.errorStream)).use { it.readText().trim() }
            val code = process.waitFor()
            process.destroy()
            ShellResult(code, stdout, stderr)
        } catch (e: Exception) {
            // Fallback to standard shell if Shizuku binder drops
            execInternal(command, useSu = false)
        }
    }
}
