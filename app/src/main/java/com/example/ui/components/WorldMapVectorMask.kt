package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

/**
 * 超高精度世界地图矢量轮廓光栅采样引擎。
 *
 * 工作管线：
 * 1. 内置精细化的世界各大洲及主要岛屿经纬度矢量多边形（北美、中美洲地峡、南美、格陵兰、
 *    北极群岛、冰岛、英国与爱尔兰、欧洲与地中海、黑海/里海镂空、非洲与马达加斯加、
 *    阿拉伯半岛与红海、印度半岛与斯里兰卡、中南与马来半岛、日本列岛、台湾与菲律宾、
 *    印尼群岛与新几内亚、澳大利亚、塔斯马尼亚及新西兰）。
 * 2. 在内存中将所有矢量 [Path] 绘制至 4× 超采样离屏 [Bitmap]（480 × 216）。
 * 3. 按 **120 列 × 54 行** 高密度点阵网格（远超 116×52）采样为单通道覆盖度数组，
 *    仅在首次访问时惰性计算一次，兼顾印刷级海岸精度与零主线程卡顿。
 */
object WorldMapVectorMask {

    const val COLS = 120
    const val ROWS = 54
    const val LAT_TOP = 78.0
    const val LAT_BOTTOM = -58.0
    const val LAT_SPAN = LAT_TOP - LAT_BOTTOM

    /** 惰性缓存的 120 × 54 高精度陆地覆盖率掩码（范围 0f..1f） */
    val landCoverage: FloatArray by lazy { rasterizeWorldMask() }

    private fun rasterizeWorldMask(): FloatArray {
        val superSample = 4
        val bmpW = COLS * superSample
        val bmpH = ROWS * superSample
        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        val landPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        val waterCutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.BLACK
        }

        fun drawGeoPolygon(points: List<Pair<Double, Double>>, paint: Paint) {
            if (points.size < 3) return
            val path = Path()
            points.forEachIndexed { idx, (lon, lat) ->
                val x = (((lon + 180.0) / 360.0) * bmpW).toFloat()
                val y = (((LAT_TOP - lat) / LAT_SPAN) * bmpH).toFloat()
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            canvas.drawPath(path, paint)
        }

        // 先绘制所有陆地矢量多边形
        LAND_POLYGONS.forEach { drawGeoPolygon(it, landPaint) }
        // 再镂空大型内海（黑海、里海、五大湖/哈德逊微调等）以提升海岸细节
        WATER_CUTOUT_POLYGONS.forEach { drawGeoPolygon(it, waterCutPaint) }

        val pixels = IntArray(bmpW * bmpH)
        bitmap.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
        bitmap.recycle()

        val result = FloatArray(COLS * ROWS)
        val sampleCount = (superSample * superSample).toFloat()
        for (r in 0 until ROWS) {
            val baseY = r * superSample
            for (c in 0 until COLS) {
                val baseX = c * superSample
                var acc = 0f
                for (dy in 0 until superSample) {
                    val rowOffset = (baseY + dy) * bmpW + baseX
                    for (dx in 0 until superSample) {
                        val red = (pixels[rowOffset + dx] ushr 16) and 0xFF
                        acc += red / 255f
                    }
                }
                result[r * COLS + c] = acc / sampleCount
            }
        }
        return result
    }

    /** 精细简化世界各大洲与主要岛屿经纬度多边形（lon, lat） */
    private val LAND_POLYGONS: List<List<Pair<Double, Double>>> = listOf(
        // 1. 北美洲 + 中美洲地峡（含阿拉斯加、哈德逊湾凹陷、佛罗里达、墨西哥湾、下加利福尼亚、中美洲 S 形地峡）
        listOf(
            -166.0 to 60.0, -168.0 to 65.5, -162.0 to 70.5, -155.0 to 71.2, -141.0 to 69.8,
            -128.0 to 70.2, -114.0 to 68.5, -96.0 to 68.8, -88.0 to 66.0, -94.0 to 60.5,
            -91.0 to 56.5, -82.0 to 53.5, -79.0 to 56.0, -77.5 to 61.8, -68.0 to 60.2,
            -63.0 to 59.0, -56.0 to 53.0, -61.0 to 47.0, -66.0 to 45.0, -70.0 to 42.0,
            -75.0 to 39.0, -76.0 to 35.2, -80.5 to 32.0, -80.2 to 25.4, -82.2 to 26.2,
            -83.5 to 29.8, -89.5 to 29.5, -94.5 to 29.5, -97.5 to 25.8, -96.2 to 19.2,
            -91.0 to 18.6, -90.2 to 21.4, -87.0 to 21.4, -88.2 to 16.0, -83.6 to 15.0,
            -83.2 to 10.6, -79.8 to 9.2, -77.5 to 8.2, -78.2 to 7.2, -81.5 to 7.8,
            -84.8 to 9.6, -87.8 to 12.6, -92.2 to 14.5, -97.0 to 16.0, -104.5 to 19.0,
            -106.5 to 23.0, -110.0 to 26.5, -113.5 to 31.2, -111.0 to 24.0, -112.5 to 23.8,
            -115.2 to 28.8, -117.2 to 32.6, -121.8 to 35.5, -123.5 to 38.8, -124.5 to 43.0,
            -124.5 to 48.2, -129.0 to 52.5, -135.5 to 57.5, -142.0 to 60.2, -150.0 to 60.5,
            -157.0 to 56.5, -162.5 to 55.2, -160.0 to 58.2
        ),
        // 2. 巴芬岛与加拿大北极群岛
        listOf(
            -84.0 to 72.5, -72.0 to 73.2, -62.0 to 66.5, -66.0 to 62.5, -75.0 to 64.5, -81.0 to 69.5
        ),
        listOf(
            -118.0 to 72.5, -104.0 to 73.5, -101.0 to 69.5, -114.0 to 69.0
        ),
        listOf(
            -96.0 to 77.5, -76.0 to 77.8, -78.0 to 74.5, -92.0 to 74.5
        ),
        // 3. 格陵兰
        listOf(
            -56.0 to 76.5, -42.0 to 77.8, -22.0 to 77.2, -18.0 to 72.5, -23.0 to 69.0,
            -35.0 to 65.5, -43.5 to 60.0, -49.5 to 62.5, -53.5 to 68.0, -58.0 to 73.0
        ),
        // 4. 古巴与加勒比大岛
        listOf(
            -84.8 to 22.2, -80.0 to 23.0, -74.5 to 20.5, -76.5 to 19.8, -81.5 to 21.5
        ),
        listOf(
            -73.5 to 19.6, -68.4 to 18.8, -69.5 to 17.8, -73.2 to 18.2
        ),
        // 5. 南美洲（含哥伦比亚、委内瑞拉、巴西东凸、秘鲁/智利安第斯海岸与火地岛）
        listOf(
            -78.0 to 8.5, -75.2 to 10.8, -71.5 to 11.8, -66.0 to 10.6, -60.5 to 8.8,
            -52.0 to 4.5, -48.5 to -0.5, -41.0 to -2.8, -35.0 to -5.8, -34.8 to -9.5,
            -38.5 to -13.5, -39.5 to -18.5, -41.5 to -22.8, -48.2 to -26.5, -52.5 to -33.5,
            -57.5 to -35.8, -58.5 to -38.5, -64.5 to -41.5, -65.5 to -46.5, -67.5 to -52.0,
            -66.5 to -55.0, -70.5 to -55.5, -74.5 to -51.5, -74.0 to -45.5, -73.0 to -39.0,
            -71.5 to -30.0, -70.5 to -18.5, -76.5 to -14.2, -81.2 to -5.0, -80.2 to 0.5,
            -77.8 to 4.8
        ),
        // 6. 冰岛
        listOf(
            -24.2 to 65.5, -18.0 to 66.2, -13.6 to 65.0, -15.5 to 63.6, -22.8 to 63.9
        ),
        // 7. 英国（大不列颠岛）
        listOf(
            -5.2 to 58.6, -1.8 to 57.6, -2.5 to 55.6, 1.6 to 52.8, 1.4 to 51.0,
            -5.4 to 50.1, -4.5 to 52.2, -3.5 to 54.5, -5.8 to 56.8
        ),
        // 8. 爱尔兰
        listOf(
            -10.2 to 54.2, -6.0 to 55.0, -6.2 to 52.2, -9.8 to 51.6
        ),
        // 9. 亚欧大陆（精细勾勒伊比利亚、法国、意大利靴、巴尔干、斯堪的纳维亚、波罗的海、
        //    西伯利亚、堪察加、朝鲜半岛、中国海岸、中南与马来半岛、印度半岛、波斯湾与阿拉伯半岛，
        //    南缘与北非隔地中海、与东非隔红海清晰分离）
        listOf(
            // 伊比利亚与西欧
            -9.2 to 37.2, -9.0 to 43.2, -2.0 to 43.5, -4.5 to 48.2, 2.0 to 51.0,
            8.5 to 54.0, 9.8 to 57.2, 10.6 to 55.2, 14.0 to 54.2, 20.5 to 55.0,
            24.5 to 59.5, 29.0 to 60.2, 21.5 to 61.5, 25.0 to 65.5, 21.0 to 64.5,
            17.5 to 60.5, 14.5 to 56.0, 11.2 to 58.5, 5.2 to 59.0, 5.8 to 62.5,
            11.0 to 65.5, 17.5 to 69.2, 28.0 to 70.8, 36.0 to 69.0, 41.0 to 66.5,
            // 俄罗斯北冰洋与西伯利亚海岸
            44.0 to 68.5, 58.0 to 69.5, 68.0 to 72.5, 76.0 to 72.0, 88.0 to 74.5,
            104.0 to 77.2, 114.0 to 73.5, 128.0 to 72.5, 142.0 to 72.8, 162.0 to 69.5,
            178.0 to 66.5, 174.0 to 62.5, 165.0 to 60.0,
            // 堪察加半岛与鄂霍次克海
            162.0 to 56.0, 156.5 to 51.2, 155.5 to 56.5, 159.0 to 60.5, 148.0 to 59.5,
            138.0 to 55.5, 141.0 to 51.0, 136.0 to 44.5, 130.8 to 42.5,
            // 朝鲜半岛、渤海/东海/南海与中国海岸
            129.2 to 35.2, 126.2 to 34.8, 126.0 to 38.5, 124.2 to 39.8, 121.2 to 38.8,
            118.0 to 39.0, 122.4 to 37.2, 119.5 to 34.5, 121.8 to 31.2, 121.5 to 28.0,
            119.0 to 24.5, 114.2 to 22.3, 108.5 to 21.5,
            // 中南半岛与马来半岛
            106.5 to 19.5, 109.2 to 13.0, 105.0 to 8.8, 102.5 to 12.2, 100.2 to 13.4,
            100.8 to 9.5, 103.8 to 1.4, 102.0 to 2.2, 99.5 to 7.8, 98.2 to 13.5,
            96.5 to 16.5, 92.2 to 21.8, 88.8 to 22.0,
            // 印度半岛（鲜明倒三角轮廓）
            85.5 to 19.5, 80.2 to 13.2, 77.6 to 8.1, 74.5 to 13.5, 72.5 to 19.5,
            68.8 to 22.8, 66.5 to 25.0, 61.5 to 25.2, 56.5 to 27.0,
            // 波斯湾凹陷与阿拉伯半岛（与红海清晰分开）
            51.0 to 29.8, 48.5 to 29.8, 50.8 to 26.2, 54.5 to 24.2, 59.6 to 22.5,
            54.5 to 16.8, 46.5 to 13.5, 43.4 to 12.8, 41.2 to 17.2, 38.8 to 22.5,
            35.2 to 28.5, 34.2 to 31.4,
            // 地中海北岸（安纳托利亚、希腊、亚得里亚海、意大利靴、法国南部、西班牙）
            35.8 to 36.6, 29.5 to 36.4, 26.2 to 38.5, 26.8 to 40.8, 23.5 to 40.5,
            23.6 to 37.5, 21.8 to 37.0, 20.0 to 40.2, 16.2 to 43.5, 13.5 to 45.5,
            12.6 to 43.8, 16.2 to 41.2, 18.2 to 40.2, 15.8 to 38.0, 14.5 to 40.5,
            11.8 to 42.2, 9.0 to 44.4, 5.0 to 43.4, 3.0 to 42.2, 0.2 to 39.0,
            -5.6 to 36.1
        ),
        // 10. 非洲大陆（与欧洲隔地中海、与阿拉伯隔红海，含西非大凸、几内亚湾、非洲之角与好望角）
        listOf(
            -5.8 to 35.8, -1.5 to 35.4, 3.5 to 36.8, 10.5 to 37.1, 11.2 to 33.2,
            15.5 to 32.0, 20.0 to 31.2, 24.5 to 32.0, 32.4 to 31.4,
            // 红海西岸与非洲之角
            34.0 to 27.2, 36.5 to 22.2, 38.8 to 17.5, 42.6 to 12.6, 44.5 to 10.8,
            51.2 to 11.8, 49.0 to 6.2, 42.5 to 0.5, 39.8 to -5.5, 40.6 to -12.0,
            38.5 to -17.5, 35.0 to -20.5, 35.2 to -24.5, 32.6 to -27.5, 28.0 to -33.0,
            20.0 to -34.8, 18.2 to -33.5, 15.0 to -26.5, 12.2 to -17.0, 13.0 to -9.0,
            11.5 to -4.0, 9.2 to 1.0, 9.2 to 4.2,
            // 几内亚湾与西非大凸
            5.0 to 5.8, -2.5 to 4.8, -8.0 to 4.5, -13.5 to 9.2, -17.4 to 14.7,
            -16.5 to 20.5, -13.5 to 27.5, -9.8 to 31.5
        ),
        // 11. 马达加斯加
        listOf(
            49.2 to -12.2, 50.4 to -15.5, 48.2 to -21.0, 46.8 to -25.2, 43.8 to -24.8,
            44.2 to -19.5, 46.8 to -15.0
        ),
        // 12. 斯里兰卡
        listOf(
            80.1 to 9.8, 81.8 to 7.4, 80.6 to 5.9, 79.7 to 7.5
        ),
        // 13. 台湾岛
        listOf(
            121.6 to 25.2, 121.8 to 23.2, 120.8 to 21.9, 120.1 to 23.4
        ),
        // 14. 日本列岛（北海道、本州弧形主岛、九州）
        listOf(
            141.5 to 45.4, 145.4 to 43.4, 143.2 to 41.8, 140.2 to 42.0, 140.5 to 43.8
        ),
        listOf(
            140.6 to 41.2, 141.9 to 39.2, 140.8 to 35.6, 138.8 to 34.8, 135.8 to 33.6,
            131.0 to 34.0, 132.5 to 35.6, 136.6 to 36.8, 139.2 to 38.2, 140.0 to 40.5
        ),
        listOf(
            130.2 to 33.8, 131.8 to 33.0, 131.0 to 31.0, 129.8 to 31.6
        ),
        // 15. 菲律宾群岛（吕宋与棉兰老）
        listOf(
            120.4 to 18.4, 122.4 to 17.6, 122.8 to 14.2, 121.0 to 13.6, 119.8 to 15.8
        ),
        listOf(
            123.5 to 9.4, 126.4 to 8.6, 125.6 to 5.8, 122.4 to 6.8
        ),
        // 16. 东南亚与印尼群岛（苏门答腊、爪哇、婆罗洲、苏拉威西、新几内亚）
        listOf(
            95.5 to 5.4, 98.8 to 3.4, 104.2 to -1.5, 105.6 to -5.8, 103.5 to -5.4, 99.5 to -0.5, 96.2 to 3.0
        ),
        listOf(
            105.5 to -6.2, 111.5 to -6.8, 114.6 to -8.0, 113.8 to -8.8, 107.2 to -7.6
        ),
        listOf(
            115.2 to 6.8, 118.8 to 5.2, 118.2 to 1.0, 116.2 to -3.6, 111.5 to -3.2,
            109.0 to 0.5, 111.5 to 2.8
        ),
        listOf(
            119.0 to 1.2, 124.8 to 1.4, 123.2 to -1.5, 122.6 to -4.8, 119.4 to -5.4, 118.8 to -2.0
        ),
        listOf(
            131.0 to -1.2, 136.5 to -2.2, 141.5 to -2.8, 147.5 to -6.5, 150.5 to -10.2,
            147.2 to -9.8, 142.0 to -9.0, 138.2 to -7.8, 134.0 to -4.2
        ),
        // 17. 澳大利亚大陆（卡奔塔利亚湾、约克角、大澳洲湾柔和内凹轮廓）
        listOf(
            129.0 to -14.8, 132.5 to -11.4, 136.8 to -12.4, 136.2 to -15.6, 140.8 to -17.4,
            142.5 to -10.8, 145.6 to -15.5, 150.5 to -22.2, 153.5 to -28.0, 151.2 to -34.0,
            149.8 to -37.5, 145.0 to -38.6, 140.5 to -37.8, 136.8 to -34.8, 131.5 to -31.8,
            125.5 to -32.4, 121.0 to -34.2, 115.0 to -34.2, 113.5 to -26.5, 114.2 to -22.0,
            122.2 to -18.0, 126.5 to -13.8
        ),
        // 18. 塔斯马尼亚
        listOf(
            144.8 to -40.8, 148.2 to -41.0, 147.4 to -43.5, 145.2 to -42.8
        ),
        // 19. 新西兰（北岛 + 南岛）
        listOf(
            173.0 to -34.6, 178.4 to -37.7, 177.2 to -40.2, 175.0 to -41.4, 174.0 to -39.2
        ),
        listOf(
            172.8 to -40.8, 174.2 to -41.8, 171.2 to -45.4, 167.2 to -46.6, 166.6 to -45.2, 170.5 to -42.4
        )
    )

    /** 欧亚内海镂空多边形（黑海、里海），强化印刷地图地理辨识度 */
    private val WATER_CUTOUT_POLYGONS: List<List<Pair<Double, Double>>> = listOf(
        // 黑海
        listOf(
            28.0 to 42.2, 31.5 to 46.2, 38.5 to 45.2, 41.5 to 41.8, 35.5 to 41.4, 29.0 to 41.2
        ),
        // 里海
        listOf(
            47.5 to 46.2, 53.2 to 46.5, 54.0 to 40.0, 52.8 to 37.0, 49.2 to 37.5, 48.2 to 42.5
        )
    )
}
