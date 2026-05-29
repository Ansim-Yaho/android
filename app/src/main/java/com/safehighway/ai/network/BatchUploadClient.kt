package com.safehighway.ai.network

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Optional post-drive upload client. It is never used for driving-time safety decisions.
 */
class BatchUploadClient(private val baseUrl: String = "https://api.safehighway.com/") {

    private val tag = "BatchUploadClient"
    private val apiService: InferenceApiService

    init {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }

        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(loggingInterceptor)
            .retryOnConnectionFailure(true)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

        apiService = retrofit.create(InferenceApiService::class.java)
    }

    suspend fun uploadTripBatch(request: BatchUploadRequest): Boolean {
        return try {
            val response = apiService.uploadTripBatch(request)
            response.isSuccessful && response.body()?.status == "SUCCESS"
        } catch (e: Exception) {
            Log.e(tag, "Batch upload failed. It can be retried later: ${e.message}")
            false
        }
    }
}
