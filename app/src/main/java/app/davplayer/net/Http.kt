package app.davplayer.net

import app.davplayer.data.ServerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * 폴더 목록, 음악·영상 스트리밍, 자막·앨범아트 다운로드가 모두 이 클라이언트를 거칩니다.
 * - 요청 주소에 맞는 서버의 아이디/비밀번호를 Basic 인증으로 자동 첨부
 * - '자체 서명 인증서 허용'을 켠 서버로 가는 요청만 인증서 검증을 생략
 */
class Http(private val servers: ServerRepository) {

    private val secure: OkHttpClient = OkHttpClient.Builder()
        // 네트워크 인터셉터로 두어야 리다이렉트된 요청에도 (같은 서버라면) 인증이 다시 붙습니다
        .addNetworkInterceptor(AuthInterceptor(servers))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val insecure: OkHttpClient by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ctx = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        }
        secure.newBuilder()
            .sslSocketFactory(ctx.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    val callFactory: Call.Factory = object : Call.Factory {
        override fun newCall(request: Request): Call {
            val allowInsecure = servers.forUrl(request.url)?.allowInsecure == true
            return (if (allowInsecure) insecure else secure).newCall(request)
        }
    }

    fun fetchBytesBlocking(url: HttpUrl): ByteArray {
        callFactory.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body?.bytes() ?: ByteArray(0)
        }
    }

    suspend fun fetchBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        fetchBytesBlocking(url.toHttpUrl())
    }

    private class AuthInterceptor(private val servers: ServerRepository) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            if (req.header("Authorization") != null) return chain.proceed(req)
            val s = servers.forUrl(req.url)
            if (s == null || s.username.isEmpty()) return chain.proceed(req)
            val auth = Credentials.basic(s.username, s.password, Charsets.UTF_8)
            return chain.proceed(req.newBuilder().header("Authorization", auth).build())
        }
    }
}
