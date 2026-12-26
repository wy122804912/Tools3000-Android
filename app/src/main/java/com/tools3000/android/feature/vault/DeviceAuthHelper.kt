package com.tools3000.android.feature.vault

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

sealed class DeviceAuthResult {
    data object Verified : DeviceAuthResult()
    data object Cancelled : DeviceAuthResult()
    data object NotConfigured : DeviceAuthResult()
    data class Failed(val message: String) : DeviceAuthResult()
}

object DeviceAuthHelper {
    private const val PROMPT_TITLE = "验证手机通行证"

    fun findActivity(context: Context): Activity? {
        var cur: Context? = context
        while (cur is ContextWrapper) {
            if (cur is Activity) return cur
            cur = cur.baseContext
        }
        return null
    }

    fun isDeviceSecure(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isDeviceSecure
    }

    @Suppress("DEPRECATION")
    fun createLegacyCredentialIntent(context: Context, reason: String): Intent? {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return null
        if (!km.isDeviceSecure) return null
        return km.createConfirmDeviceCredentialIntent(PROMPT_TITLE, reason)
    }

    /**
     * 拉起系统手机通行证（指纹/人脸/锁屏密码/PIN/图案）。
     * API 26–28 使用 [onNeedLegacyIntent] 交给 ActivityResultLauncher 启动。
     */
    fun authenticate(
        context: Context,
        reason: String,
        onNeedLegacyIntent: (Intent) -> Unit,
        onResult: (DeviceAuthResult) -> Unit,
    ) {
        if (!isDeviceSecure(context)) {
            onResult(DeviceAuthResult.NotConfigured)
            return
        }
        val activity = findActivity(context)
        if (activity == null) {
            onResult(DeviceAuthResult.Failed("无法获取当前页面，请重试"))
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val intent = createLegacyCredentialIntent(context, reason)
            if (intent == null) {
                onResult(DeviceAuthResult.NotConfigured)
            } else {
                onNeedLegacyIntent(intent)
            }
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                onResult(DeviceAuthResult.Verified)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                when (errorCode) {
                    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                    -> onResult(DeviceAuthResult.Cancelled)
                    BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL ->
                        onResult(DeviceAuthResult.NotConfigured)
                    else -> onResult(
                        DeviceAuthResult.Failed(errString?.toString().orEmpty().ifBlank { "身份验证失败" }),
                    )
                }
            }

            override fun onAuthenticationFailed() {
                // 系统提示重试，不直接终止认证会话
            }
        }

        val builder = BiometricPrompt.Builder(activity)
            .setTitle(PROMPT_TITLE)
            .setSubtitle(reason)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }

        runCatching {
            builder.build().authenticate(CancellationSignal(), executor, callback)
        }.onFailure { err ->
            onResult(DeviceAuthResult.Failed(err.message ?: "无法启动手机通行证验证"))
        }
    }
}
