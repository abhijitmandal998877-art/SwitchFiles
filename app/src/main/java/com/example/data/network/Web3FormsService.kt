package com.example.data.network

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST

interface Web3FormsService {
    @FormUrlEncoded
    @POST("submit")
    suspend fun submitContactForm(
        @Field("access_key") accessKey: String,
        @Field("name") name: String,
        @Field("email") email: String,
        @Field("message") message: String
    ): Response<ResponseBody>
}
