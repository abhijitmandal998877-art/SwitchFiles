package com.example.data.network

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.Headers
import retrofit2.http.POST

interface Web3FormsService {
    @Headers(
        "User-Agent: Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/90.0.4430.91 Mobile Safari/537.36",
        "Accept: application/json",
        "Referer: https://web3forms.com/"
    )
    @FormUrlEncoded
    @POST("submit")
    suspend fun submitContactForm(
        @Field("access_key") accessKey: String,
        @Field("name") name: String,
        @Field("email") email: String,
        @Field("message") message: String
    ): Response<ResponseBody>
}
