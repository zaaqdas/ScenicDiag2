package com.scenic.diag

import android.content.Context
import org.json.JSONObject
import java.util.Locale

data class DdtParamDef(
    val name: String,
    val sentBytes: String,
    val firstByte: Int,     // В DDT2000 нумерация с 1 (байт 1-2 = ответ 61 XX)
    val bitOffset: Int,
    val bitsCount: Int,
    val bytesCount: Int,
    val isSigned: Boolean,
    val step: Double,
    val offset: Double,
    val divideBy: Double,
    val unit: String
)

object DdtJsonParser {

    /**
     * Загружает все читаемые параметры (запросы 21xx / 22xx) из любого JSON-файла DDT2000 в папке assets
     */
    fun loadParametersFromAsset(context: Context, assetFileName: String): List<DdtParamDef> {
        val result = mutableListOf<DdtParamDef>()
        try {
            val jsonStr = context.assets.open(assetFileName).bufferedReader().use { it.readText() }
            val root = JSONObject(jsonStr)
            val dataObj = root.optJSONObject("data") ?: return result
            val requestsArr = root.optJSONArray("requests") ?: return result

            for (i in 0 until requestsArr.length()) {
                val req = requestsArr.getJSONObject(i)
                val sent = req.optString("sentbytes", "").replace(" ", "").uppercase()
                // Берем только запросы чтения данных (сервисы 21 и 22)
                if (!sent.startsWith("21") && !sent.startsWith("22")) continue

                val recvItems = req.optJSONArray("receiveddata") ?: continue
                for (j in 0 until recvItems.length()) {
                    val item = recvItems.getJSONObject(j)
                    val paramName = item.optString("name", "")
                    val firstByte = item.optInt("firstbyte", 3)
                    val bitOffset = item.optInt("bitoffset", 0)

                    val def = dataObj.optJSONObject(paramName) ?: continue
                    if (!def.optBoolean("scaled", false)) continue

                    val bitsCount = def.optInt("bitscount", 8)
                    val bytesCount = def.optInt("bytescount", (bitsCount + 7) / 8)
                    val isSigned = def.optBoolean("signed", false)
                    val step = def.optDouble("step", 1.0)
                    val offset = def.optDouble("offset", 0.0)
                    val div = def.optDouble("divideby", 1.0).let { if (it == 0.0) 1.0 else it }
                    val unit = def.optString("unit", "")

                    result.add(
                        DdtParamDef(
                            name = paramName,
                            sentBytes = sent,
                            firstByte = firstByte,
                            bitOffset = bitOffset,
                            bitsCount = bitsCount,
                            bytesCount = bytesCount,
                            isSigned = isSigned,
                            step = step,
                            offset = offset,
                            divideBy = div,
                            unit = unit
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        return result
    }

    /**
     * Вычисляет точное значение параметра по сырому hex-ответу ЭБУ и формуле из JSON
     */
    fun decodeValue(rawHexResponse: String, p: DdtParamDef): String {
        val clean = rawHexResponse.replace(" ", "").uppercase()
        val expectedHeader = "6" + p.sentBytes.substring(1)
        val idx = clean.indexOf(expectedHeader)
        if (idx == -1) return "---"

        // В DDT2000 firstByte=1 соответствует началу ответа (61 XX ...), поэтому смещение в символах = (firstByte - 1) * 2
        val charStart = idx + (p.firstByte - 1) * 2
        val charLen = p.bytesCount * 2
        if (clean.length < charStart + charLen) return "---"

        val hexSlice = clean.substring(charStart, charStart + charLen)
        var rawVal = hexSlice.toLongOrNull(16) ?: return "---"

        if (p.isSigned) {
            val maxSigned = 1L shl (p.bitsCount - 1)
            val fullRange = 1L shl p.bitsCount
            if (rawVal >= maxSigned) rawVal -= fullRange
        }

        val phys = ((rawVal * p.step) + p.offset) / p.divideBy
        val formatted = if (p.step < 1.0 || p.divideBy > 1.0) {
            String.format(Locale.US, "%.2f", phys)
        } else {
            String.format(Locale.US, "%.0f", phys)
        }
        return "$formatted ${p.unit}".trim()
    }
}

