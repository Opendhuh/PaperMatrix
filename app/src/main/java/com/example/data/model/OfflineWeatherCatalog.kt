package com.example.data.model

/**
 * 纯离线内置多城市气象数据集。
 *
 * 覆盖东亚、欧洲、北美与北欧多个典型时区坐标，支持卡片 1 点阵世界地图的
 * 精准经纬度坐标定位、昼夜太阳高度角联动与简明点阵气象预报。
 */
object OfflineWeatherCatalog {

    val cities: List<WeatherCity> = listOf(
        WeatherCity(
            id = "beijing",
            nameCn = "北京",
            nameEn = "BEIJING",
            timeZoneId = "Asia/Shanghai",
            latitude = 39.90,
            longitude = 116.40,
            temperatureC = 14,
            lowC = 6,
            highC = 17,
            humidityPercent = 38,
            windKmh = 14,
            condition = WeatherCondition.CLEAR,
            forecastSummary = "晴朗干爽 · 午后微风 · 空气质量优",
            hourlyPreview = listOf("09H" to 11, "12H" to 15, "15H" to 17, "18H" to 13, "21H" to 9)
        ),
        WeatherCity(
            id = "shanghai",
            nameCn = "上海",
            nameEn = "SHANGHAI",
            timeZoneId = "Asia/Shanghai",
            latitude = 31.23,
            longitude = 121.47,
            temperatureC = 19,
            lowC = 13,
            highC = 22,
            humidityPercent = 64,
            windKmh = 18,
            condition = WeatherCondition.PARTLY_CLOUDY,
            forecastSummary = "多云间晴 · 东南风三级 · 体感舒适",
            hourlyPreview = listOf("09H" to 16, "12H" to 20, "15H" to 22, "18H" to 18, "21H" to 15)
        ),
        WeatherCity(
            id = "shenzhen",
            nameCn = "深圳",
            nameEn = "SHENZHEN",
            timeZoneId = "Asia/Shanghai",
            latitude = 22.54,
            longitude = 114.05,
            temperatureC = 25,
            lowC = 20,
            highC = 27,
            humidityPercent = 72,
            windKmh = 16,
            condition = WeatherCondition.RAIN,
            forecastSummary = "阵雨转多云 · 湿度偏高 · 出行备伞",
            hourlyPreview = listOf("09H" to 23, "12H" to 26, "15H" to 27, "18H" to 24, "21H" to 22)
        ),
        WeatherCity(
            id = "tokyo",
            nameCn = "东京",
            nameEn = "TOKYO",
            timeZoneId = "Asia/Tokyo",
            latitude = 35.68,
            longitude = 139.69,
            temperatureC = 16,
            lowC = 10,
            highC = 19,
            humidityPercent = 52,
            windKmh = 12,
            condition = WeatherCondition.CLEAR,
            forecastSummary = "秋日澄澈 · 能见度佳 · 夜间微凉",
            hourlyPreview = listOf("09H" to 13, "12H" to 17, "15H" to 19, "18H" to 15, "21H" to 12)
        ),
        WeatherCity(
            id = "london",
            nameCn = "伦敦",
            nameEn = "LONDON",
            timeZoneId = "Europe/London",
            latitude = 51.51,
            longitude = -0.13,
            temperatureC = 10,
            lowC = 6,
            highC = 12,
            humidityPercent = 81,
            windKmh = 21,
            condition = WeatherCondition.FOG,
            forecastSummary = "晨间薄雾 · 阴转零星小雨 · 建议外套",
            hourlyPreview = listOf("09H" to 8, "12H" to 11, "15H" to 12, "18H" to 10, "21H" to 7)
        ),
        WeatherCity(
            id = "new_york",
            nameCn = "纽约",
            nameEn = "NEW YORK",
            timeZoneId = "America/New_York",
            latitude = 40.71,
            longitude = -74.01,
            temperatureC = 12,
            lowC = 7,
            highC = 15,
            humidityPercent = 55,
            windKmh = 19,
            condition = WeatherCondition.PARTLY_CLOUDY,
            forecastSummary = "多云微风 · 哈德逊河畔体感偏凉",
            hourlyPreview = listOf("09H" to 9, "12H" to 13, "15H" to 15, "18H" to 12, "21H" to 9)
        ),
        WeatherCity(
            id = "san_francisco",
            nameCn = "旧金山",
            nameEn = "SAN FRAN",
            timeZoneId = "America/Los_Angeles",
            latitude = 37.77,
            longitude = -122.42,
            temperatureC = 15,
            lowC = 11,
            highC = 18,
            humidityPercent = 69,
            windKmh = 23,
            condition = WeatherCondition.FOG,
            forecastSummary = "湾区海雾 · 午后转晴 · 海风显著",
            hourlyPreview = listOf("09H" to 12, "12H" to 16, "15H" to 18, "18H" to 14, "21H" to 12)
        ),
        WeatherCity(
            id = "reykjavik",
            nameCn = "雷克雅未克",
            nameEn = "REYKJAVIK",
            timeZoneId = "Atlantic/Reykjavik",
            latitude = 64.15,
            longitude = -21.94,
            temperatureC = 1,
            lowC = -3,
            highC = 3,
            humidityPercent = 76,
            windKmh = 27,
            condition = WeatherCondition.SNOW,
            forecastSummary = "零星微雪 · 高纬极光窗口 · 注意保暖",
            hourlyPreview = listOf("09H" to -1, "12H" to 2, "15H" to 3, "18H" to 0, "21H" to -2)
        )
    )

    fun findById(id: String): WeatherCity = cities.firstOrNull { it.id == id } ?: cities.first()
}
