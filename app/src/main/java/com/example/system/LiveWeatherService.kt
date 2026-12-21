package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.example.data.model.OfflineWeatherCatalog
import com.example.data.model.WeatherCity
import com.example.data.model.WeatherCondition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * 实时定位 + Open-Meteo 联网天气服务（免 API Key，含 30 分钟本地持久化缓存与断网保留机制）。
 *
 * 定位与气象策略：
 * 1. 自动模式（`cityId == "auto"`）：
 *    - 若已授予定位权限（`ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION`），优先通过系统
 *      [LocationManager] 获取真实经纬度并反地理编码解析城市名；
 *    - 未授权或系统定位暂不可用时，自动调用免 Key 的公开 HTTPS IP 定位接口兜底获取经纬度与城市名。
 * 2. 手动模式：使用用户选定城市的精准经纬度调用 Open-Meteo 拉取真实实时气象与未来 5 时段逐小时预报。
 * 3. 本地缓存：按目标键持久化上次成功结果至私有 SharedPreferences（TTL = 30 分钟），
 *    网络异常时自动保留上次成功数据，不覆盖为空白或异常值。
 */
class LiveWeatherService(private val context: Context) {

    companion object {
        const val AUTO_CITY_ID = "auto"
        const val DEFAULT_MANUAL_CITY_ID = "beijing"
        const val CACHE_TTL_MS = 30L * 60L * 1000L
        const val PREFS_NAME = "papermatrix_live_weather_cache"
        private const val KEY_HAD_LOCATION_PERMISSION = "had_system_location_permission"

        /** 向用户明确披露天气与定位数据的外发服务地址 */
        const val PRIVACY_DISCLOSURE_SUMMARY =
            "天气查询会将当前选定城市或定位经纬度发送至 Open-Meteo (api.open-meteo.com)；" +
                "仅在您主动启用自动定位且未授予系统定位权限时，才会请求公开 IP 定位服务 " +
                "(ipwho.is / get.geojs.io / ipapi.co) 推断城市与坐标。撤销定位权限后将自动清理本地历史定位坐标。"

        /** 将标准 WMO 天气状态码映射为点阵图标（晴 / 多云 / 阴 / 雨 / 雪 / 雾）与中文实况描述 */
        fun mapWmoWeatherCode(code: Int): Pair<WeatherCondition, String> = when (code) {
            0 -> WeatherCondition.CLEAR to "晴空万里"
            1 -> WeatherCondition.CLEAR to "大部晴朗"
            2 -> WeatherCondition.PARTLY_CLOUDY to "局部多云"
            3 -> WeatherCondition.OVERCAST to "阴天厚云"
            45, 48 -> WeatherCondition.FOG to "轻雾弥漫"
            51, 53, 55 -> WeatherCondition.RAIN to "细雨毛毛"
            56, 57 -> WeatherCondition.RAIN to "冻毛毛雨"
            61, 63 -> WeatherCondition.RAIN to "小到中雨"
            65 -> WeatherCondition.RAIN to "较强降雨"
            66, 67 -> WeatherCondition.RAIN to "冻雨天气"
            71, 73 -> WeatherCondition.SNOW to "小到中雪"
            75, 77 -> WeatherCondition.SNOW to "强降雪"
            80, 81, 82 -> WeatherCondition.RAIN to "阵雨天气"
            85, 86 -> WeatherCondition.SNOW to "阵雪天气"
            95, 96, 99 -> WeatherCondition.RAIN to "雷阵雨"
            else -> WeatherCondition.PARTLY_CLOUDY to "多云"
        }
    }

    private data class ResolvedLocation(
        val latitude: Double,
        val longitude: Double,
        val nameCn: String,
        val nameEn: String,
        val timeZoneId: String,
        val fromSystemGps: Boolean
    )

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /** 检查是否已授予任意前台定位权限 */
    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    /**
     * 检测系统定位权限是否被用户撤销：
     * - 若当前已授权，记录授权状态返回 false；
     * - 若此前曾授权但现在已被撤销，立即清理本地缓存的自动定位坐标并返回 true。
     */
    fun checkAndCleanupIfLocationPermissionRevoked(): Boolean {
        val grantedNow = hasLocationPermission()
        val grantedBefore = prefs.getBoolean(KEY_HAD_LOCATION_PERMISSION, false)
        if (grantedNow) {
            if (!grantedBefore) {
                prefs.edit().putBoolean(KEY_HAD_LOCATION_PERMISSION, true).apply()
            }
            return false
        }
        if (grantedBefore) {
            clearAutoLocationCache()
            prefs.edit().putBoolean(KEY_HAD_LOCATION_PERMISSION, false).apply()
            return true
        }
        return false
    }

    /** 清理自动定位模式缓存的经纬度与城市记录（用于权限撤销或切换回手选城市时） */
    fun clearAutoLocationCache() {
        prefs.edit().remove("cache_$AUTO_CITY_ID").apply()
    }

    /** 同步读取本地缓存的上次成功气象数据（若无缓存则返回 null） */
    fun loadCachedWeather(cityId: String): WeatherCity? {
        val raw = prefs.getString("cache_$cityId", null) ?: return null
        return runCatching { deserializeWeatherCity(raw) }.getOrNull()
    }

    /** 判断指定城市缓存是否在 30 分钟有效期内 */
    fun isCacheFresh(city: WeatherCity?, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (city == null || !city.isLiveData || city.updatedAtMillis <= 0L) return false
        return (nowMillis - city.updatedAtMillis) < CACHE_TTL_MS
    }

    /**
     * 获取实时天气：
     * - 未强制刷新且 30 分钟缓存有效时，直接返回缓存；
     * - 否则联网拉取 Open-Meteo 实时气象并更新本地缓存；
     * - 联网失败时自动回退保留上次成功缓存（若历史无缓存则返回 null，由调用方保留既有兜底数据）。
     */
    suspend fun fetchLiveWeather(
        cityId: String,
        forceRefresh: Boolean
    ): Result<WeatherCity> = withContext(Dispatchers.IO) {
        val cached = loadCachedWeather(cityId)
        if (!forceRefresh && isCacheFresh(cached)) {
            return@withContext Result.success(cached!!)
        }

        val resolved = if (cityId == AUTO_CITY_ID) {
            resolveAutoLocation(cached)
        } else {
            val preset = OfflineWeatherCatalog.findById(cityId)
            ResolvedLocation(
                latitude = preset.latitude,
                longitude = preset.longitude,
                nameCn = preset.nameCn,
                nameEn = preset.nameEn,
                timeZoneId = preset.timeZoneId,
                fromSystemGps = false
            )
        }

        if (resolved == null) {
            return@withContext if (cached != null) {
                Result.success(cached)
            } else {
                Result.failure(IllegalStateException("无法获取定位信息"))
            }
        }

        val fetched = runCatching {
            queryOpenMeteo(
                cityId = cityId,
                location = resolved,
                isAutoLocated = cityId == AUTO_CITY_ID
            )
        }.getOrNull()

        if (fetched != null) {
            saveCachedWeather(cityId, fetched)
            Result.success(fetched)
        } else if (cached != null) {
            // 网络异常时严格保留上次成功数据
            Result.failure(IllegalStateException("气象服务暂不可用，已保留上次数据"))
        } else {
            Result.failure(IllegalStateException("网络异常，暂时无法刷新天气"))
        }
    }

    // ==================== 定位解析：系统定位优先 + 公开 IP 定位兜底 ====================

    private suspend fun resolveAutoLocation(cached: WeatherCity?): ResolvedLocation? {
        // 1. 若已授予定位权限，优先通过系统 LocationManager 获取真实经纬度
        if (hasLocationPermission()) {
            val sysLoc = fetchSystemLocation()
            if (sysLoc != null) {
                val (cnName, enName) = reverseGeocodeNames(sysLoc.latitude, sysLoc.longitude)
                val tzId = TimeZone.getDefault().id
                return ResolvedLocation(
                    latitude = sysLoc.latitude,
                    longitude = sysLoc.longitude,
                    nameCn = cnName,
                    nameEn = enName,
                    timeZoneId = tzId,
                    fromSystemGps = true
                )
            }
        }

        // 2. 未授予定位权限或系统定位无结果：调用免 Key 公开 HTTPS IP 定位接口兜底
        val ipLoc = fetchIpGeolocation()
        if (ipLoc != null) return ipLoc

        // 3. 若已有历史成功定位缓存，沿用其经纬度尝试更新 Open-Meteo 天气
        if (cached != null) {
            return ResolvedLocation(
                latitude = cached.latitude,
                longitude = cached.longitude,
                nameCn = cached.nameCn,
                nameEn = cached.nameEn,
                timeZoneId = cached.timeZoneId,
                fromSystemGps = false
            )
        }

        return null
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchSystemLocation(): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }

        var bestLastKnown: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
            if (loc != null) {
                if (bestLastKnown == null || loc.time > bestLastKnown.time) {
                    bestLastKnown = loc
                }
            }
        }

        // 若上次缓存定位在 20 分钟以内，直接使用以实现秒级响应
        val now = System.currentTimeMillis()
        if (bestLastKnown != null && (now - bestLastKnown.time) < 20L * 60L * 1000L) {
            return bestLastKnown
        }

        // Android 11+ 主动请求一次轻量定位（3.5 秒超时保护）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val activeProvider = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false) ->
                    LocationManager.FUSED_PROVIDER
                runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) ->
                    LocationManager.NETWORK_PROVIDER
                runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) ->
                    LocationManager.GPS_PROVIDER
                else -> null
            }

            if (activeProvider != null) {
                val fresh = withTimeoutOrNull(3_500L) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        runCatching {
                            lm.getCurrentLocation(
                                activeProvider,
                                signal,
                                context.mainExecutor
                            ) { location ->
                                if (cont.isActive) cont.resume(location)
                            }
                        }.onFailure {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (fresh != null) return fresh
            }
        }

        return bestLastKnown
    }

    private suspend fun reverseGeocodeNames(lat: Double, lon: Double): Pair<String, String> {
        val cnAddr = runCatching { queryGeocoderAddress(lat, lon, Locale.SIMPLIFIED_CHINESE) }.getOrNull()
        val enAddr = runCatching { queryGeocoderAddress(lat, lon, Locale.US) }.getOrNull()

        val rawCn = cnAddr?.locality?.takeIf { it.isNotBlank() }
            ?: cnAddr?.subAdminArea?.takeIf { it.isNotBlank() }
            ?: cnAddr?.adminArea?.takeIf { it.isNotBlank() }
        val rawEn = enAddr?.locality?.takeIf { it.isNotBlank() }
            ?: enAddr?.subAdminArea?.takeIf { it.isNotBlank() }
            ?: enAddr?.adminArea?.takeIf { it.isNotBlank() }

        if (rawCn != null || rawEn != null) {
            val cleanCn = (rawCn ?: rawEn!!).removeSuffix("市").take(10)
            val cleanEn = (rawEn ?: cleanCn).uppercase(Locale.US).take(14)
            return cleanCn to cleanEn
        }

        // 若系统未内置 Geocoder 服务，回退尝试 IP 定位获取可读城市名
        val ipHint = fetchIpGeolocation()
        if (ipHint != null) {
            return ipHint.nameCn to ipHint.nameEn
        }

        return "当前位置" to "LOCAL"
    }

    private suspend fun queryGeocoderAddress(lat: Double, lon: Double, locale: Locale): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, locale)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withTimeoutOrNull(2_500L) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocation(lat, lon, 1) { addresses ->
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
        }
    }

    /** 免 API Key 公开 HTTPS IP 定位兜底（多节点顺位容灾） */
    private fun fetchIpGeolocation(): ResolvedLocation? {
        // 节点 1：ipwho.is（HTTPS，免 Key，返回精确经纬度、城市与 IANA 时区）
        runCatching {
            val body = httpGetString("https://ipwho.is/", timeoutMs = 4_500) ?: return@runCatching null
            val json = JSONObject(body)
            if (json.optBoolean("success", false)) {
                val lat = json.optDouble("latitude", Double.NaN)
                val lon = json.optDouble("longitude", Double.NaN)
                if (!lat.isNaN() && !lon.isNaN()) {
                    val city = json.optString("city").takeIf { it.isNotBlank() }
                        ?: json.optString("region").takeIf { it.isNotBlank() }
                        ?: "LOCAL"
                    val tzId = json.optJSONObject("timezone")?.optString("id")
                        ?.takeIf { it.isNotBlank() } ?: TimeZone.getDefault().id
                    val matchedCn = matchKnownChineseCityName(city)
                    return ResolvedLocation(
                        latitude = lat,
                        longitude = lon,
                        nameCn = matchedCn ?: city.take(10),
                        nameEn = city.uppercase(Locale.US).take(14),
                        timeZoneId = tzId,
                        fromSystemGps = false
                    )
                }
            }
            null
        }.getOrNull()?.let { return it }

        // 节点 2：get.geojs.io（HTTPS，免 Key）
        runCatching {
            val body = httpGetString("https://get.geojs.io/v1/ip/geo.json", timeoutMs = 4_500)
                ?: return@runCatching null
            val json = JSONObject(body)
            val lat = json.optString("latitude").toDoubleOrNull()
            val lon = json.optString("longitude").toDoubleOrNull()
            if (lat != null && lon != null) {
                val city = json.optString("city").takeIf { it.isNotBlank() }
                    ?: json.optString("region").takeIf { it.isNotBlank() }
                    ?: "LOCAL"
                val tzId = json.optString("timezone").takeIf { it.isNotBlank() }
                    ?: TimeZone.getDefault().id
                val matchedCn = matchKnownChineseCityName(city)
                return ResolvedLocation(
                    latitude = lat,
                    longitude = lon,
                    nameCn = matchedCn ?: city.take(10),
                    nameEn = city.uppercase(Locale.US).take(14),
                    timeZoneId = tzId,
                    fromSystemGps = false
                )
            }
            null
        }.getOrNull()?.let { return it }

        // 节点 3：ipapi.co（HTTPS，免 Key）
        runCatching {
            val body = httpGetString("https://ipapi.co/json/", timeoutMs = 4_500) ?: return@runCatching null
            val json = JSONObject(body)
            val lat = json.optDouble("latitude", Double.NaN)
            val lon = json.optDouble("longitude", Double.NaN)
            if (!lat.isNaN() && !lon.isNaN()) {
                val city = json.optString("city").takeIf { it.isNotBlank() }
                    ?: json.optString("region").takeIf { it.isNotBlank() }
                    ?: "LOCAL"
                val tzId = json.optString("timezone").takeIf { it.isNotBlank() }
                    ?: TimeZone.getDefault().id
                val matchedCn = matchKnownChineseCityName(city)
                return ResolvedLocation(
                    latitude = lat,
                    longitude = lon,
                    nameCn = matchedCn ?: city.take(10),
                    nameEn = city.uppercase(Locale.US).take(14),
                    timeZoneId = tzId,
                    fromSystemGps = false
                )
            }
            null
        }.getOrNull()?.let { return it }

        return null
    }

    // ==================== Open-Meteo 实时气象解析 ====================

    private fun queryOpenMeteo(
        cityId: String,
        location: ResolvedLocation,
        isAutoLocated: Boolean
    ): WeatherCity {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m" +
                "&hourly=temperature_2m&daily=temperature_2m_max,temperature_2m_min" +
                "&timezone=auto&forecast_days=2",
            location.latitude,
            location.longitude
        )
        val body = httpGetString(url, timeoutMs = 6_000)
            ?: throw IllegalStateException("Open-Meteo 请求失败")
        val root = JSONObject(body)

        val apiTz = root.optString("timezone").takeIf { it.isNotBlank() } ?: location.timeZoneId
        val current = root.getJSONObject("current")
        val tempC = current.getDouble("temperature_2m").roundToInt()
        val humidity = current.optDouble("relative_humidity_2m", 50.0).roundToInt().coerceIn(0, 100)
        val windKmh = current.optDouble("wind_speed_10m", 0.0).roundToInt().coerceAtLeast(0)
        val wmoCode = current.optInt("weather_code", 0)
        val currentIsoTime = current.optString("time", "")

        val daily = root.optJSONObject("daily")
        val maxArr = daily?.optJSONArray("temperature_2m_max")
        val minArr = daily?.optJSONArray("temperature_2m_min")
        val highC = if (maxArr != null && maxArr.length() > 0) maxArr.getDouble(0).roundToInt() else tempC + 3
        val lowC = if (minArr != null && minArr.length() > 0) minArr.getDouble(0).roundToInt() else tempC - 3

        val hourly = root.optJSONObject("hourly")
        val hourlyPreview = parseNextFiveHourlySlots(hourly, currentIsoTime, tempC)

        val (condition, descCn) = mapWmoWeatherCode(wmoCode)
        val locTag = when {
            isAutoLocated && location.fromSystemGps -> "GPS实况"
            isAutoLocated -> "IP定位实况"
            else -> "Open-Meteo实况"
        }

        return WeatherCity(
            id = cityId,
            nameCn = location.nameCn,
            nameEn = location.nameEn,
            timeZoneId = apiTz,
            latitude = location.latitude,
            longitude = location.longitude,
            temperatureC = tempC,
            lowC = minOf(lowC, tempC),
            highC = maxOf(highC, tempC),
            humidityPercent = humidity,
            windKmh = windKmh,
            condition = condition,
            forecastSummary = "$descCn · $locTag",
            hourlyPreview = hourlyPreview,
            isLiveData = true,
            isAutoLocated = isAutoLocated,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    /**
     * 从 Open-Meteo `hourly` 数组中定位当前整点，向后采样未来 5 个每 3 小时一档的逐小时气温预报。
     */
    private fun parseNextFiveHourlySlots(
        hourly: JSONObject?,
        currentIsoTime: String,
        fallbackTemp: Int
    ): List<Pair<String, Int>> {
        val times = hourly?.optJSONArray("time")
        val temps = hourly?.optJSONArray("temperature_2m")
        if (times == null || temps == null || times.length() == 0) {
            return listOf("09H", "12H", "15H", "18H", "21H").map { it to fallbackTemp }
        }

        // Open-Meteo current.time 格式如 "2026-11-30T14:15"，匹配小时前缀 "2026-11-30T14"
        val hourPrefix = currentIsoTime.take(13)
        var startIdx = 0
        if (hourPrefix.length == 13) {
            for (i in 0 until times.length()) {
                if (times.optString(i).startsWith(hourPrefix)) {
                    startIdx = i
                    break
                }
            }
        }

        val slots = mutableListOf<Pair<String, Int>>()
        val stepHours = 3
        for (slot in 0 until 5) {
            val idx = (startIdx + 1 + slot * stepHours).coerceAtMost(times.length() - 1)
            val timeStr = times.optString(idx)
            val hh = timeStr.substringAfter('T', "00").take(2)
            val tempVal = temps.optDouble(idx, fallbackTemp.toDouble()).roundToInt()
            slots += "${hh}H" to tempVal
        }
        return slots
    }

    private fun matchKnownChineseCityName(englishCity: String): String? {
        val norm = englishCity.trim().lowercase(Locale.US)
        val table = mapOf(
            "beijing" to "北京",
            "shanghai" to "上海",
            "shenzhen" to "深圳",
            "guangzhou" to "广州",
            "hangzhou" to "杭州",
            "chengdu" to "成都",
            "chongqing" to "重庆",
            "nanjing" to "南京",
            "wuhan" to "武汉",
            "xian" to "西安",
            "xi'an" to "西安",
            "suzhou" to "苏州",
            "tianjin" to "天津",
            "hong kong" to "香港",
            "taipei" to "台北",
            "tokyo" to "东京",
            "osaka" to "大阪",
            "seoul" to "首尔",
            "singapore" to "新加坡",
            "london" to "伦敦",
            "paris" to "巴黎",
            "new york" to "纽约",
            "san francisco" to "旧金山",
            "los angeles" to "洛杉矶",
            "seattle" to "西雅图",
            "sydney" to "悉尼",
            "reykjavik" to "雷克雅未克"
        )
        return table[norm]
    }

    private fun httpGetString(urlString: String, timeoutMs: Int): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "PaperMatrixLauncher/1.0")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    // ==================== 本地 JSON 缓存序列化 ====================

    private fun saveCachedWeather(cityId: String, city: WeatherCity) {
        val json = JSONObject().apply {
            put("id", city.id)
            put("nameCn", city.nameCn)
            put("nameEn", city.nameEn)
            put("timeZoneId", city.timeZoneId)
            put("latitude", city.latitude)
            put("longitude", city.longitude)
            put("temperatureC", city.temperatureC)
            put("lowC", city.lowC)
            put("highC", city.highC)
            put("humidityPercent", city.humidityPercent)
            put("windKmh", city.windKmh)
            put("condition", city.condition.name)
            put("forecastSummary", city.forecastSummary)
            put("isLiveData", city.isLiveData)
            put("isAutoLocated", city.isAutoLocated)
            put("updatedAtMillis", city.updatedAtMillis)
            val arr = JSONArray()
            city.hourlyPreview.forEach { (h, t) ->
                arr.put(JSONObject().put("h", h).put("t", t))
            }
            put("hourly", arr)
        }
        prefs.edit().putString("cache_$cityId", json.toString()).apply()
    }

    private fun deserializeWeatherCity(raw: String): WeatherCity {
        val obj = JSONObject(raw)
        val condName = obj.optString("condition", WeatherCondition.PARTLY_CLOUDY.name)
        val cond = runCatching { WeatherCondition.valueOf(condName) }.getOrDefault(WeatherCondition.PARTLY_CLOUDY)
        val hourlyArr = obj.optJSONArray("hourly")
        val hourlyList = mutableListOf<Pair<String, Int>>()
        if (hourlyArr != null) {
            for (i in 0 until hourlyArr.length()) {
                val item = hourlyArr.optJSONObject(i) ?: continue
                hourlyList += item.optString("h", "00H") to item.optInt("t", 0)
            }
        }
        return WeatherCity(
            id = obj.optString("id", AUTO_CITY_ID),
            nameCn = obj.optString("nameCn", "本地"),
            nameEn = obj.optString("nameEn", "LOCAL"),
            timeZoneId = obj.optString("timeZoneId", TimeZone.getDefault().id),
            latitude = obj.optDouble("latitude", 39.90),
            longitude = obj.optDouble("longitude", 116.40),
            temperatureC = obj.optInt("temperatureC", 18),
            lowC = obj.optInt("lowC", 12),
            highC = obj.optInt("highC", 22),
            humidityPercent = obj.optInt("humidityPercent", 50),
            windKmh = obj.optInt("windKmh", 10),
            condition = cond,
            forecastSummary = obj.optString("forecastSummary", "实时气象"),
            hourlyPreview = hourlyList.ifEmpty {
                listOf("09H" to 15, "12H" to 19, "15H" to 21, "18H" to 18, "21H" to 15)
            },
            isLiveData = obj.optBoolean("isLiveData", true),
            isAutoLocated = obj.optBoolean("isAutoLocated", false),
            updatedAtMillis = obj.optLong("updatedAtMillis", 0L)
        )
    }
}
