package com.rohit.jarvis

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/** Fingerprint / face / PIN lock for the JARVIS app screen (the voice assistant keeps working). */
object AppLock {
    fun authenticate(act: Activity, onOk: () -> Unit, onFail: () -> Unit) {
        val secure = (act.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure
        if (Build.VERSION.SDK_INT < 28 || !secure) { onOk(); return }
        try {
            val b = BiometricPrompt.Builder(act).setTitle("JARVIS is locked").setSubtitle("Verify it's you")
            if (Build.VERSION.SDK_INT >= 30) {
                b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            } else {
                b.setNegativeButton("Cancel", act.mainExecutor) { _, _ -> onFail() }
            }
            b.build().authenticate(CancellationSignal(), act.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { onOk() }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { onFail() }
            })
        } catch (_: Exception) { onOk() }
    }
}
