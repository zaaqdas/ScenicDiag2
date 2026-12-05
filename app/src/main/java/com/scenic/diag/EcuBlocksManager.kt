package com.scenic.diag

import java.util.Locale

enum class EcuBlockType(val title: String) {
    FUEL_INJECTORS("1. Топливная и Форсунки"),
    TURBO_MAF_EGR("2. Турбина, ДМРВ и ЕГР"),
    START_PEDALS("3. Запуск, Педали и Электрика"),
    OTHER_ECUS("4. АБС / Подушки / UCH и Тесты")
}

data class BlockParamRow(
    val name: String,
    val value: String,
    val normHint: String,
    val isAlert: Boolean = false
)

object EcuBlocksManager {

    fun readEngineBlock(elm: ElmBluetoothManager, block: EcuBlockType): List<BlockParamRow> {
        val rows = mutableListOf<BlockParamRow>()
        val u16 = RenaultDecoder::u16
        val u8 = RenaultDecoder::u8
        val ext = RenaultDecoder::extractPayload

        when (block) {
            EcuBlockType.FUEL_INJECTORS -> {
                val b3 = ext(elm.sendFast("21B3", 450), "61B3")
                Thread.sleep(50)
                val b1 = ext(elm.sendFast("21B1", 450), "61B1")
                Thread.sleep(50)
                val b4 = ext(elm.sendFast("21B4", 450), "61B4")
                Thread.sleep(50)
                val ae = ext(elm.sendFast("21AE", 450), "61AE")

                val railAct = if (b3.length >= 16) u16(b3, 0) / 10 else 0
                val railReq = if (b3.length >= 16) u16(b3, 1) / 10 else 0
                val drvPwm = if (b3.length >= 24) (u16(b3, 5) / 100.0).coerceIn(0.0, 100.0) else 0.0
                val injQty = if (b1.length >= 16) u16(b1, 2) / 100.0 else 0.0
                val tFuel = if (ae.length >= 12) (u16(ae, 1) * 0.1) - 40.0 else 0.0

                val cyl1 = if (b4.length >= 16) (u16(b4, 2).toShort() / 100.0) else 0.0
                val cyl2 = if (b4.length >= 16) (u16(b4, 3).toShort() / 100.0) else 0.0
                val cyl3 = if (b4.length >= 20) (u16(b4, 4).toShort() / 100.0) else 0.0
                val cyl4 = if (b4.length >= 24) (u16(b4, 5).toShort() / 100.0) else 0.0

                rows.add(BlockParamRow("Давление в рампе (ФАКТ)", "$railAct бар", "ХХ: 250–310 бар", railAct in 1..210))
                rows.add(BlockParamRow("Давление в рампе (ЦЕЛЬ)", "$railReq бар", "Заданное ЭБУ"))
                rows.add(BlockParamRow("Регулятор ТНВД (DRV)", String.format(Locale.US, "%.1f %%", drvPwm), "ХХ: 15–25%", drvPwm > 35.0))
                rows.add(BlockParamRow("Цикловая подача", String.format(Locale.US, "%.2f мг/ц", injQty), "ХХ: 3.8–5.5 мг/ц"))
                rows.add(BlockParamRow("Температура топлива", String.format(Locale.US, "%.1f °C", tFuel), "Датчик на ТНВД"))
                rows.add(BlockParamRow("Коррекция Форсунка №1", String.format(Locale.US, "%+.2f мг/ц", cyl1), "Норма: -2.0..+2.0", kotlin.math.abs(cyl1) > 2.5))
                rows.add(BlockParamRow("Коррекция Форсунка №2", String.format(Locale.US, "%+.2f мг/ц", cyl2), "Норма: -2.0..+2.0", kotlin.math.abs(cyl2) > 2.5))
                rows.add(BlockParamRow("Коррекция Форсунка №3", String.format(Locale.US, "%+.2f мг/ц", cyl3), "Норма: -2.0..+2.0", kotlin.math.abs(cyl3) > 2.5))
                rows.add(BlockParamRow("Коррекция Форсунка №4", String.format(Locale.US, "%+.2f мг/ц", cyl4), "Норма: -2.0..+2.0", kotlin.math.abs(cyl4) > 2.5))
            }
            EcuBlockType.TURBO_MAF_EGR -> {
                val b2 = ext(elm.sendFast("21B2", 450), "61B2")
                Thread.sleep(50)
                val b0 = ext(elm.sendFast("21B0", 450), "61B0")
                Thread.sleep(50)
                val ae = ext(elm.sendFast("21AE", 450), "61AE")

                val boostAct = if (b2.length >= 44) u16(b2, 0) / 3 else 0
                val boostReq = if (b2.length >= 44) u16(b2, 1) / 3 else 0
                val atm = if (b2.length >= 44) u16(b2, 10) / 3 else 0
                val n75Pwm = if (b2.length >= 24) (u16(b2, 4) / 100.0).coerceIn(0.0, 100.0) else 0.0
                val mafAct = if (b0.length >= 28) (u16(b0, 6) / 2.5).toInt() else 0
                val egrPwm = if (b0.length >= 20) (u16(b0, 3) / 100.0).coerceIn(0.0, 100.0) else 0.0
                val tAir = if (ae.length >= 16) (u16(ae, 2) * 0.1) - 40.0 else 0.0

                rows.add(BlockParamRow("Наддув турбины (ФАКТ)", "$boostAct мбар", "ХХ: ~1000, Газ: 1700+", boostAct > 2350))
                rows.add(BlockParamRow("Наддув турбины (ЦЕЛЬ)", "$boostReq мбар", "Расчетное ЭБУ"))
                rows.add(BlockParamRow("Клапан турбины N75", String.format(Locale.US, "%.1f %%", n75Pwm), "ХХ: 65–85%"))
                rows.add(BlockParamRow("Расходомер (ДМРВ)", "$mafAct мг/ц", "ХХ: 260–500, Газ: 850+"))
                rows.add(BlockParamRow("Клапан ЕГР (EGR)", String.format(Locale.US, "%.1f %%", egrPwm), "0% = закрыт"))
                rows.add(BlockParamRow("Температура воздуха", String.format(Locale.US, "%.1f °C", tAir), "На впуске (ДМРВ)"))
                rows.add(BlockParamRow("Атмосферное давление", "$atm мбар", "Датчик в ЭБУ"))
            }

            EcuBlockType.START_PEDALS -> {
                val a9 = ext(elm.sendFast("21A9", 450), "61A9")
                Thread.sleep(50)
                val ac = ext(elm.sendFast("21AC", 450), "61AC")
                Thread.sleep(50)
                val ae = ext(elm.sendFast("21AE", 450), "61AE")
                Thread.sleep(50)
                val bf = ext(elm.sendFast("21BF", 450), "61BF")

                val volt = elm.sendFast("ATRV", 250).replace("V", "", true).trim()
                elm.sendFast("ATSH 82 ${elm.ecuAddr} F1", 150)

                val syncByte = if (a9.length >= 2) u8(a9, 0) else 0
                val isSynced = (syncByte and 0x01) != 0 || syncByte > 0
                val ped1Mv = if (ac.length >= 24) u16(ac, 4) else 0
                val ped2Mv = if (ac.length >= 28) u16(ac, 5) else 0
                val pedPct = ((ped1Mv - 750).coerceAtLeast(0) / 31.0).coerceIn(0.0, 100.0)
                val tCool = if (ae.length >= 8) (u16(ae, 0) * 0.1) - 40.0 else 0.0
                val immoByte = if (bf.length >= 4) u8(bf, 1) else 0

                rows.add(BlockParamRow("Синхронизация ДПКВ/ДПРВ", if (isSynced) "ДА (ОК)" else "НЕТ!", "Разрешение на впрыск", !isSynced))
                rows.add(BlockParamRow("Иммобилайзер", if (immoByte != 0) "РАЗБЛОКИРОВАН" else "ПРОВЕРКА", "Код BF: $bf"))
                rows.add(BlockParamRow("Педаль газа (%)", String.format(Locale.US, "%.1f %%", pedPct), "0% = отпущена"))
                rows.add(BlockParamRow("Педаль дорожка 1 / 2", "$ped1Mv / $ped2Mv мВ", "Двойной потенциометр"))
                rows.add(BlockParamRow("Температура ОЖ (ДТОЖ)", String.format(Locale.US, "%.1f °C", tCool), "Норма: 80–92 °C", tCool > 103.0))
                rows.add(BlockParamRow("Напряжение АКБ", "$volt В", "Заведен: 13.8–14.5 В"))
            }

            EcuBlockType.OTHER_ECUS -> {
                rows.add(BlockParamRow("Режим", "Тесты и Кузовные ЭБУ", "Выберите действие ниже"))
            }
        }
        return rows
    }

    /**
     * Опрос ошибок соседних блоков Renault (АБС, Подушки, ЦКБС) с расшифровкой по словарю
     */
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

    /**
     * Тест исполнительных механизмов двигателя (KWP2000 сервис 30 - InputOutputControlByLocalIdentifier)
     */
    fun runActuatorTest(elm: ElmBluetoothManager, testName: String, actuatorIdHex: String): String {
        elm.sendFast("ATPC", 200)
        elm.sendFast("ATSP5", 250)
        elm.sendFast("ATSH 82 ${elm.ecuAddr} F1", 200)
        elm.sendFast(elm.activeSessionCmd, 600)
        Thread.sleep(60)

        // Запуск теста (30 <ID> 07 - кратковременная активация на 3-5 секунд)
        val resp = elm.sendKwp("30${actuatorIdHex}07", 900).replace(" ", "").uppercase()
        return when {
            resp.contains("70") -> "$testName: АКТИВИРОВАНО! Прислушайтесь к щелчку/работе (3–5 сек)."
            resp.contains("7F3022") -> "$testName: отклонено ЭБУ (условия не соблюдены — заглушите мотор, включите зажигание)."
            resp.contains("7F3011") || resp.contains("7F3012") -> "$testName: команда не поддерживается этой прошивкой ЭБУ."
            else -> "$testName: ответ ЭБУ -> $resp"
        }
    }
}
