package dev.hearth.integrations

import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.WeatherRepository
import dev.hearth.model.Weather
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Current weather from Open-Meteo (free, no key). */
class OpenMeteoWeather(private val http: HttpClient, private val config: ConfigRepository) : WeatherRepository {
    private val _w = MutableStateFlow<Weather?>(null)
    override val weather: StateFlow<Weather?> = _w.asStateFlow()

    override suspend fun refresh() {
        val c = config.config.value.connections
        runCatching {
            val body = http.get("https://api.open-meteo.com/v1/forecast?latitude=${c.latitude}&longitude=${c.longitude}&current=temperature_2m,weather_code,relative_humidity_2m,apparent_temperature&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1").bodyAsText()
            val o = WireJson.parseToJsonElement(body).jsonObject
            val cur = o["current"]!!.jsonObject
            val daily = o["daily"]?.jsonObject
            val code = cur["weather_code"]!!.jsonPrimitive.int
            _w.value = Weather(
                cur["temperature_2m"]!!.jsonPrimitive.double.toInt(), code, label(code),
                daily?.get("temperature_2m_max")?.jsonArray?.firstOrNull()?.jsonPrimitive?.double?.toInt(),
                daily?.get("temperature_2m_min")?.jsonArray?.firstOrNull()?.jsonPrimitive?.double?.toInt(),
                humidity = cur["relative_humidity_2m"]?.jsonPrimitive?.doubleOrNull?.toInt(),
                feelsLikeC = cur["apparent_temperature"]?.jsonPrimitive?.doubleOrNull?.toInt(),
                aqi = _w.value?.aqi,
            )
        }
        // Air quality comes from a second, separate service; a failure there keeps the weather.
        runCatching {
            val body = http.get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${c.latitude}&longitude=${c.longitude}&current=us_aqi").bodyAsText()
            val aqi = WireJson.parseToJsonElement(body).jsonObject["current"]?.jsonObject?.get("us_aqi")?.jsonPrimitive?.doubleOrNull?.toInt()
            _w.value = _w.value?.copy(aqi = aqi)
        }
    }

    companion object {
        fun label(code: Int) = when (code) {
            0 -> "Trời quang"; 1, 2 -> "Ít mây"; 3 -> "Nhiều mây"; 45, 48 -> "Sương mù"
            in 51..57 -> "Mưa phùn"; in 61..67 -> "Mưa"; in 80..82 -> "Mưa rào"; in 95..99 -> "Dông"
            else -> "Có mây"
        }
    }
}
