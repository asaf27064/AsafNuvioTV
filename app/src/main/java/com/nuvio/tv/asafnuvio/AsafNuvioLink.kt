package com.nuvio.tv.asafnuvio

import com.nuvio.tv.data.remote.supabase.DeviceLoginStartResult
import java.net.URLEncoder

/**
 * AsafNuvio TV: the sign-in QR leads to the AsafNuvio site instead of nuvio.tv. The sign-in itself stays Nuvio's
 * (the same device code, the same polling): the site sets the build up if needed and approves the code with the
 * viewer's own Nuvio account (approve_device_login_session, or approve_tv_login_session for the legacy flow), so a
 * new viewer gets the whole build on the TV from one scan.
 */
object AsafNuvioLink {
    const val SITE = "https://asafnuvio.asaf27064.workers.dev"

    fun rewrite(result: DeviceLoginStartResult): DeviceLoginStartResult {
        if (result.userCode.isBlank()) return result
        val code = URLEncoder.encode(result.userCode, "UTF-8")
        val kind = if (result.legacy) "tv" else "device"
        return result.copy(
            verificationUri = "$SITE/link",
            verificationUriComplete = "$SITE/link?code=$code&k=$kind"
        )
    }
}
