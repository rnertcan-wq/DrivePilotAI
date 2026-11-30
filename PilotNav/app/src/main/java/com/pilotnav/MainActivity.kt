package com.pilotnav

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.pilotnav.ui.NavigationScreen
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HttpRequestUtil.setOkHttpClient(
            OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "PilotNav/0.3 Android https://github.com/rnertcan-wq/DrivePilotAI")
                    .build()
                chain.proceed(request)
            }.build()
        )
        MapLibre.getInstance(this)
        setContent { NavigationScreen() }
    }
}
