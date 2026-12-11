package app.vitranslator.phone

import android.os.Build
import android.util.Log
import java.security.Security
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext

/**
 * gamefa 0.6.6 (owner 2026-12-11, F149: "they say Android 8 gives this error": no secure connection at login): Android 8
 * and 9 know TLS up to 1.2, and the sites' addresses answered 1.3 only. On those two the app brings its own TLS
 * (Conscrypt, the same library newer Androids have inside); the certificates are checked with the phone's as before.
 */
object Tls {
    /** What the support report says of it: "system", "own" or why it could not. */
    @Volatile
    var state = "system"
        private set

    fun start() {
        if (Build.VERSION.SDK_INT >= 29) return
        state = try {
            val own = org.conscrypt.Conscrypt.newProvider()
            Security.insertProviderAt(own, 1)
            val tls = SSLContext.getInstance("TLS", own)
            tls.init(null, null, null)
            HttpsURLConnection.setDefaultSSLSocketFactory(tls.socketFactory)
            "own"
        } catch (e: Throwable) {
            // (a phone whose processor the library isn't for: as before)
            Log.w("Tls", "the app's own TLS", e)
            "failed: $e"
        }
    }
}
