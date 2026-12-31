package com.hiono.launcher

import android.content.Context
import android.hardware.fingerprint.FingerprintManager
import android.os.CancellationSignal

/**
 * Pembaca sidik jari langsung di layar kunci, tanpa dialog sistem (memakai FingerprintManager).
 * Sebagian HP dengan sensor di dalam layar butuh dialog sistem; untuk itu ikon bisa diketuk.
 */
@Suppress("DEPRECATION")
class InlineFinger(private val ctx: Context) {
    private val fm: FingerprintManager? = runCatching { ctx.getSystemService(FingerprintManager::class.java) }.getOrNull()
    private var cancel: CancellationSignal? = null

    fun available(): Boolean = runCatching { fm != null && fm.isHardwareDetected && fm.hasEnrolledFingerprints() }.getOrDefault(false)

    fun start(onOk: () -> Unit, onFail: () -> Unit, onErr: (Int) -> Unit) {
        stop()
        val c = CancellationSignal()
        cancel = c
        runCatching {
            fm?.authenticate(
                null, c, 0,
                object : FingerprintManager.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult?) { if (!c.isCanceled) onOk() }
                    override fun onAuthenticationFailed() { if (!c.isCanceled) onFail() }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { if (!c.isCanceled) onErr(errorCode) }
                },
                null,
            )
        }.onFailure { onErr(-1) }
    }

    fun stop() {
        runCatching { cancel?.cancel() }
        cancel = null
    }
}
