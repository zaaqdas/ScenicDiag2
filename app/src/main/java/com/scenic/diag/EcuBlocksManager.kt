package com.scenic.diag

import java.util.Locale

enum class EcuBlockType(val title: String) {
    FUEL_INJECTORS("1. Топливная, Форсунки и IMA"),
    TURBO_MAF_EGR("2. Турбина, ДМРВ, ЕГР и Давления"),
    START_PEDALS("3. Педали, Электрика и Реле (21AD)"),
    OTHER_ECUS("4. Тесты Clip (30xx) и Кузовные ЭБУ")
}

data class BlockParamRow(
    val name: String,
    val value: String,
    val normHint: String,
    val isAlert: Boolean = false
)

object EcuBlocksManager {

    // В базе Renault Clip startByte=1 соответствует началу ответа (61 XX ...)
    private fun clipU16(cleanHex: String, startByte: Int): Int {
        val pos = (startByte - 1) * 2
        if (cleanHex.length < pos + 4) return 0
        return cleanHex.substring(pos, pos + 4).toIntOrNull(16) ?: 0
    }

    private fun clipS16(cleanHex: String, startByte: Int): Int {
        return clipU16(cleanHex, startByte).toShort().toInt()
    }

    private fun clipU8(cleanHex: String, startByte: Int): Int {
        val pos = (startByte - 1) * 2
        if (cleanHex.length < pos + 2) return 0
        return cleanHex.substring(pos, pos + 2).toIntOrNull(16) ?: 0
    }

    private fun clipAscii(cleanHex: String, startByte: Int, byteLen: Int): String {
        val pos = (startByte - 1) * 2
        if (cleanHex.length < pos + byteLen * 2) return "---"
        val sb = StringBuilder()
        for (i in 0 until byteLen) {
            val b = cleanHex.substring(pos + i * 2, pos + i * 2 + 2).toIntOrNull(16) ?: 32
            sb.append(if (b in 32..126) b.toChar() else '.')
        }
        return sb.toString()
    }

    private fun extractFull(raw: String, header: String): String {
        val clean = raw.replace(" ", "").uppercase()
        val idx = clean.indexOf(header)
        return if (idx != -1) clean.substring(idx) else ""
    }

    fun readEngineBlock(elm: ElmBluetoothManager, block: EcuBlockType): List<BlockParamRow> {
        val rows = mutableListOf<BlockParamRow>()

        when (block) {
            EcuBlockType.FUEL_INJECTORS -> {
                val a9 = extractFull(elm.sendFast("21A9", 450), "61A9")
                Thread.sleep(45)
                val ab = extractFull(elm.sendFast("21AB", 450), "61AB")
                Thread.sleep(45)
                val b4 = extractFull(elm.sendFast("21B4", 450), "61B4")
                Thread.sleep(45)
                val c7 = extractFull(elm.sendFast("21C7", 450), "61C7")

                val railBar = if (a9.isNotEmpty()) clipU16(a9, 13) / 10 else 0
                val tFuel = if (a9.isNotEmpty()) (0.1 * clipU16(a9, 7)) - 273.0 else 0.0
                val injMg = if (ab.isNotEmpty()) clipS16(ab, 7) / 10.0 else 0.0
                val drvFlow = if (ab.isNotEmpty()) 10 * clipU16(ab, 15) else 0

                // Точная коррекция форсунок из 21B4 (startByte 19, 21, 23, 25 -> SNUM16 / 100)
                val cyl1 = if (b4.isNotEmpty()) clipS16(b4, 19) / 100.0 else 0.0
                val cyl2 = if (b4.isNotEmpty()) clipS16(b4, 21) / 100.0 else 0.0
                val cyl3 = if (b4.isNotEmpty()) clipS16(b4, 23) / 100.0 else 0.0
                val cyl4 = if (b4.isNotEmpty()) clipS16(b4, 25) / 100.0 else 0.0

                val ima1 = if (c7.isNotEmpty()) clipAscii(c7, 6, 6) else "---"
                val ima2 = if (c7.isNotEmpty()) clipAscii(c7, 12, 6) else "---"
                val ima3 = if (c7.isNotEmpty()) clipAscii(c7, 18, 6) else "---"
                val ima4 = if (c7.isNotEmpty()) clipAscii(c7, 24, 6) else "---"

                rows.add(BlockParamRow("Давление в рампе (_PCARB)", "$railBar бар", "ХХ: 250–310 бар", railBar in 1..210))
                rows.add(BlockParamRow("Цикловая подача (_DELCARB)", String.format(Locale.US, "%.2f мг/ц", injMg), "ХХ: 3.8–5.5 мг/ц"))
                rows.add(BlockParamRow("Регулятор расхода (_DEBREGUL)", "$drvFlow мм3/с", "Клапан ТНВД"))
                rows.add(BlockParamRow("Температура топлива (_TCARB)", String.format(Locale.US, "%.1f °C", tFuel), "Формула Clip: 0.1*Raw - 273"))
                rows.add(BlockParamRow("Форсунка №1 [IMA: $ima1]", String.format(Locale.US, "%+.2f мг/ц", cyl1), "Норма: -2.0..+2.0", kotlin.math.abs(cyl1) > 2.5))
                rows.add(BlockParamRow("Форсунка №2 [IMA: $ima2]", String.format(Locale.US, "%+.2f мг/ц", cyl2), "Норма: -2.0..+2.0", kotlin.math.abs(cyl2) > 2.5))
                rows.add(BlockParamRow("Форсунка №3 [IMA: $ima3]", String.format(Locale.US, "%+.2f мг/ц", cyl3), "Норма: -2.0..+2.0", kotlin.math.abs(cyl3) > 2.5))
                rows.add(BlockParamRow("Форсунка №4 [IMA: $ima4]", String.format(Locale.US, "%+.2f мг/ц", cyl4), "Норма: -2.0..+2.0", kotlin.math.abs(cyl4) > 2.5))
            }
            EcuBlockType.TURBO_MAF_EGR -> {
                val a9 = extractFull(elm.sendFast("21A9", 450), "61A9")
                Thread.sleep(45)
                val ab = extractFull(elm.sendFast("21AB", 450), "61AB")
                Thread.sleep(45)
                val ac = extractFull(elm.sendFast("21AC", 450), "61AC")

                val atmMbar = if (a9.isNotEmpty()) clipU16(a9, 9) else 0
                val boostAct = if (a9.isNotEmpty()) clipU16(a9, 11) else 0
                val boostDiff = if (ab.isNotEmpty()) clipS16(ab, 13) else 0
                val mafAct = if (a9.isNotEmpty()) clipU16(a9, 15) * 0.1 else 0.0
                val mafDiff = if (ab.isNotEmpty()) clipS16(ab, 9) * 0.1 else 0.0
                val egrPos = if (a9.isNotEmpty()) (4.8 * clipU16(a9, 17)) / 1000.0 else 0.0
                val egrPwm = if (ac.isNotEmpty()) 0.01 * clipU16(ac, 11) else 0.0
                val n75Pwm = if (ac.isNotEmpty()) 0.01 * clipU16(ac, 13) else 0.0
                val tAir = if (a9.isNotEmpty()) (0.1 * clipU16(a9, 5)) - 273.0 else 0.0

                rows.add(BlockParamRow("Наддув турбины (_PSURAL)", "$boostAct мбар", "Отклонение: $boostDiff мбар", boostAct > 2350))
                rows.add(BlockParamRow("Атмосферное давление (_PATM)", "$atmMbar мбар", "Барометр в ЭБУ"))
                rows.add(BlockParamRow("Клапан турбины N75 (_RCOSURAL)", String.format(Locale.US, "%.1f %%", n75Pwm), "Скважность ЭМ клапана"))
                rows.add(BlockParamRow("Расходомер ДМРВ (_DAIR)", String.format(Locale.US, "%.1f кг/ч", mafAct), String.format(Locale.US, "Откл: %+.1f кг/ч", mafDiff)))
                rows.add(BlockParamRow("Клапан ЕГР (_RCOEGR / Поз.)", String.format(Locale.US, "%.1f %% | %.2f В", egrPwm, egrPos), "Управление и датчик хода"))
                rows.add(BlockParamRow("Температура воздуха (_TAIR)", String.format(Locale.US, "%.1f °C", tAir), "На впуске (0.1*Raw - 273)"))
            }

            EcuBlockType.START_PEDALS -> {
                val a9 = extractFull(elm.sendFast("21A9", 450), "61A9")
                Thread.sleep(45)
                val aa = extractFull(elm.sendFast("21AA", 450), "61AA")
                Thread.sleep(45)
                val ac = extractFull(elm.sendFast("21AC", 450), "61AC")
                Thread.sleep(45)
                val ad = extractFull(elm.sendFast("21AD", 450), "61AD")
                Thread.sleep(45)
                val bd = extractFull(elm.sendFast("21BD", 450), "61BD")

                val uBat = if (a9.isNotEmpty()) (20.4 * clipU16(a9, 19)) / 1000.0 else 0.0
                val uSens1 = if (a9.isNotEmpty()) (17.66 * clipU16(a9, 21)) / 1000.0 else 0.0
                val uSens2 = if (a9.isNotEmpty()) (17.66 * clipU16(a9, 23)) / 1000.0 else 0.0
                val tCool = if (a9.isNotEmpty()) (0.1 * clipU16(a9, 3)) - 273.0 else 0.0

                val ped1V = if (aa.isNotEmpty()) (4.8 * clipU16(aa, 3)) / 1000.0 else 0.0
                val ped2V = if (aa.isNotEmpty()) (4.8 * clipU16(aa, 7)) / 1000.0 else 0.0
                val pedPct = if (aa.isNotEmpty()) clipU16(aa, 11) / 100.0 else 0.0
                val idleReq = if (aa.isNotEmpty()) clipU16(aa, 13) else 0
                val speedKmh = if (aa.isNotEmpty()) clipU16(aa, 17) * 0.01 else 0.0
                val syncVal = if (aa.isNotEmpty()) clipU16(aa, 19) else 0

                val immoByte = if (ac.isNotEmpty()) clipU8(ac, 24) else 0
                val immoLearned = (immoByte and 0x40) != 0
                val immoProtected = (immoByte and 0x10) != 0

                val glowOn = if (ad.isNotEmpty()) clipU16(ad, 3) > 0 else false
                val fan1On = if (ad.isNotEmpty()) clipU16(ad, 9) > 0 else false
                val fan2On = if (ad.isNotEmpty()) clipU16(ad, 11) > 0 else false
                val th1 = if (ad.isNotEmpty()) clipU16(ad, 13) > 0 else false
                val th2 = if (ad.isNotEmpty()) clipU16(ad, 15) > 0 else false
                val th3 = if (ad.isNotEmpty()) clipU16(ad, 17) > 0 else false
                val acClutch = if (ad.isNotEmpty()) clipU16(ad, 19) > 0 else false

                val bdByte6 = if (bd.isNotEmpty()) clipU8(bd, 6) else 0
                val brakePressed = (bdByte6 and 0x01) != 0
                val neutralGear = (bdByte6 and 0x10) != 0

                rows.add(BlockParamRow("Синхронизация (_SYNCHRO)", if (syncVal in 1..4) "ДА (Код $syncVal)" else "НЕТ ($syncVal)", "Разрешение на запуск", syncVal == 0))
                rows.add(BlockParamRow("Иммобилайзер (21AC)", "Обучен:${if (immoLearned) "ДА" else "НЕТ"} | Защ:${if (immoProtected) "ВКЛ" else "СНЯТА"}", "Статус Verlog", immoProtected))
                rows.add(BlockParamRow("Педаль газа (_CHARGE)", String.format(Locale.US, "%.1f %%", pedPct), String.format(Locale.US, "Дор1: %.2fВ | Дор2: %.2fВ", ped1V, ped2V)))
                rows.add(BlockParamRow("Концевики (21BD)", "Тормоз:${if (brakePressed) "НАЖАТ" else "ОТПУЩ"} | Нейтраль:${if (neutralGear) "ДА" else "НЕТ"}", "Переключатели КПП и педали"))
                rows.add(BlockParamRow("Свечи и Подогрев ОЖ (21AD)", "Свечи:${if (glowOn) "ВКЛ" else "ВЫКЛ"} | ТЭН 1/2/3: ${if (th1) "1" else "0"}/${if (th2) "1" else "0"}/${if (th3) "1" else "0"}", "Реле накала и термоплунжеры"))
                rows.add(BlockParamRow("Вентилятор и Кондиц. (21AD)", "Вент 1/2: ${if (fan1On) "ВКЛ" else "0"}/${if (fan2On) "ВКЛ" else "0"} | Муфта А/С: ${if (acClutch) "ВКЛ" else "ВЫКЛ"}", "Исполнительные реле"))
                rows.add(BlockParamRow("Питание датчиков 5В (21A9)", String.format(Locale.US, "Линия1: %.2f В | Линия2: %.2f В", uSens1, uSens2), "Опорное питание датчиков"))
                rows.add(BlockParamRow("ОЖ / АКБ / Скорость / ХХ", String.format(Locale.US, "%.1f°C | %.2fВ | %.0f км/ч | ХХ:%d", tCool, uBat, speedKmh, idleReq), "Сводка ЭБУ"))
            }

            EcuBlockType.OTHER_ECUS -> {
                rows.add(BlockParamRow("Режим", "Заводские тесты Clip и ЭБУ", "Выберите действие ниже"))
            }
        }
        return rows
    }

    fun scanSecondaryEcu(elm: ElmBluetoothManager, name: String, addrHex: String, category: String): String {
        elm.sendFast("ATPC", 250)
        Thread.sleep(300)
        elm.sendFast("ATSP5", 300)
        elm.sendFast("ATSH 82 $addrHex F1", 250)
        val init = elm.sendFast("10C0", 2500)
        if (!init.contains("50") && !init.contains("C1")) {
            elm.sendFast("ATPC", 250)
            elm.sendFast("ATSP4", 300)
            elm.sendFast("ATIIA $addrHex", 250)
            elm.sendFast("ATSH 82 $addrHex F1", 250)
            val init4 = elm.sendFast("10C0", 3500)
            if (!init4.contains("50") && !init4.contains("C1")) {
                return "$name ($addrHex): блок не ответил на K-линии."
            }
        }
        val dtcRaw = elm.sendFast("17FF00", 900)
        val parsedLines = RenaultDiagnosticsData.parseDtcResponse(dtcRaw, category)
        return "$name ($addrHex):\n" + parsedLines.joinToString("\n")
    }

    fun runActuatorTest(elm: ElmBluetoothManager, testName: String, fullHexCmd: String): String {
        elm.sendFast("ATPC", 200)
        elm.sendFast("ATSP5", 250)
        elm.sendFast("ATSH 82 ${elm.ecuAddr} F1", 200)
        elm.sendFast(elm.activeSessionCmd, 600)
        Thread.sleep(60)

        val resp = elm.sendKwp(fullHexCmd, 900).replace(" ", "").uppercase()
        return when {
            resp.contains("70") -> "$testName: АКТИВИРОВАНО ($fullHexCmd)! Слушайте щелчок/работу."
            resp.contains("7F3022") -> "$testName: отклонено ЭБУ (заглушите мотор, включите зажигание)."
            resp.contains("7F3011") || resp.contains("7F3012") -> "$testName: команда не поддерживается ЭБУ."
            else -> "$testName: ответ ЭБУ -> $resp"
        }
    }

    fun readFromDdtJson(
        elm: ElmBluetoothManager,
        params: List<DdtParamDef>
    ): List<BlockParamRow> {
        val rows = mutableListOf<BlockParamRow>()
        val groupedByCmd = params.groupBy { it.sentBytes }

        for ((cmd, cmdParams) in groupedByCmd) {
            val rawResp = elm.sendFast(cmd, 450)
            Thread.sleep(45)
            for (p in cmdParams) {
                val decoded = DdtJsonParser.decodeValue(rawResp, p)
                rows.add(
                    BlockParamRow(
                        name = p.name,
                        value = decoded,
                        normHint = "Запрос $cmd | Байт ${p.firstByte} (${p.bytesCount} б.)"
                    )
                )
            }
        }
        return rows
    }
}
