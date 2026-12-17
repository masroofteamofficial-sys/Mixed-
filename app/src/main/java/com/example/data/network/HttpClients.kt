package com.example.data.network

import android.util.Log
import com.example.security.SecretVault
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

object HttpClients {
    private val redactingInterceptor = Interceptor { chain ->
        val req = chain.request()
        val safeUrl = SecretVault.redactSecrets(req.url.toString())
        val start = System.currentTimeMillis()
        val response: Response = chain.proceed(req)
        val elapsed = System.currentTimeMillis() - start
        if (!response.isSuccessful) {
            Log.w("ApexHttp", "${req.method} $safeUrl -> HTTP ${response.code} (${elapsed}ms)")
        }
        response
    }

    val sharedOkHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .addInterceptor(redactingInterceptor)
            .build()
    }
}
