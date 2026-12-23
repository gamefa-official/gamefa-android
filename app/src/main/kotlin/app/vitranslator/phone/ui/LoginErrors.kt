package app.vitranslator.phone.ui

import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

internal object LoginErrors {
    /** A phone number inside a Persian sentence: no spaces, and whole from left to right ("0912 345 6789" came out as "6789 345 0912"). */
    fun ltr(number: String) = if (number.isEmpty()) number else "\u2066" + number.replace(" ", "") + "\u2069"

    const val offline = "گوشی اکنون به شبکه‌ای وصل نیست. وای‌فای یا دادهٔ همراه را روشن کنید."
    const val dns = "نشانی سایت گیمفا پیدا نشد (DNS). با شبکهٔ دیگری امتحان کنید."
    const val connect = "اتصال به سایت گیمفا برقرار نشد. با شبکهٔ دیگری امتحان کنید."
    const val timeout = "مهلت ارتباط با سایت گیمفا تمام شد. کمی بعد دوباره امتحان کنید."
    const val tls = "ارتباط امن با سایت گیمفا برقرار نشد (TLS)."
    const val invalid = "پاسخ سایت برای ادامهٔ ورود قابل خواندن نبود. کمی بعد دوباره امتحان کنید."

    fun transport(error: IOException, offlineNow: Boolean): String {
        if (offlineNow) return offline
        val causes = generateSequence<Throwable>(error) { it.cause }.take(12).toList()
        return when {
            causes.any { it is SSLPeerUnverifiedException || it is CertificateException } ->
                "گوشی نتوانست گواهی امنیتی سایت گیمفا را تأیید کند. تاریخ و ساعت گوشی را بررسی کنید."
            causes.any { it is SocketTimeoutException } -> timeout
            causes.any { it is UnknownHostException } -> dns
            causes.any { it is SSLException } -> tls
            causes.any { it is ConnectException || it is NoRouteToHostException } -> connect
            causes.any { it is SocketException || it is EOFException } ->
                "ارتباط با سایت گیمفا پیش از دریافت پاسخ کامل قطع شد. دوباره امتحان کنید."
            else -> "تبادل اطلاعات ورود با سایت گیمفا کامل نشد. دوباره امتحان کنید."
        }
    }

    fun http(status: Int, serverMessage: String = ""): String {
        val message = serverMessage.ifBlank {
            when (status) {
                401 -> "سایت اطلاعات ورود را نپذیرفت."
                403 -> "سایت اجازهٔ این درخواست ورود را نداد."
                408, 504 -> timeout
                429 -> "تعداد درخواست‌های ورود از حد مجاز گذشته است. کمی بعد دوباره امتحان کنید."
                in 500..599 -> "سرویس ورود گیمفا با خطا روبه‌رو شد. کمی بعد دوباره امتحان کنید."
                in 300..399 -> "سایت درخواست ورود را به نشانی دیگری هدایت کرد."
                else -> "سایت نتوانست درخواست ورود را انجام دهد."
            }
        }
        return "$message (HTTP $status)"
    }
}
