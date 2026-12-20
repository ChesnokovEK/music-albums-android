package ru.ches.musicalbums.app.data.remote

import com.squareup.moshi.JsonDataException
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Converter
import retrofit2.Retrofit
import java.io.EOFException
import java.lang.reflect.Type

internal class ItunesResponseConverterFactory : Converter.Factory() {
    override fun responseBodyConverter(
        type: Type,
        annotations: Array<Annotation>,
        retrofit: Retrofit,
    ): Converter<ResponseBody, ItunesResponseDto>? {
        if (type != ItunesResponseDto::class.java) return null
        val moshi = retrofit.nextResponseBodyConverter<ItunesResponseDto>(this, type, annotations)

        return Converter { body ->
            val bufferedBody = body.use { it.source().readByteString().toResponseBody(it.contentType()) }
            bufferedBody.use {
                try {
                    moshi.convert(it)
                } catch (error: EOFException) {
                    throw JsonDataException("Incomplete iTunes JSON response", error)
                }
            }
        }
    }
}
