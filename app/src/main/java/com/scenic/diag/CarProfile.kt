package com.scenic.diag

enum class CarProfile(val title: String, val protocolHint: String) {
    SCENIC_DCI_2001("Scenic 1 1.9 dCi (2001 EDC15)", "DCI"),
    SCENIC_DTI_1999("Scenic 1 1.9 dTi (1999 MSA15)", "DTI"),
    AUTO_UNIVERSAL("Другое авто (Автопоиск / OBD2)", "AUTO")
}

data class SensorReadings(
    val rpm: Int = 0,
    val voltage: String = "---",
    val mafMg: Int = 0,          // Расход воздуха ДМРВ (мг/цикл)
    val railBar: Int = 0,
    val injMg: Double = 0.0,
    val boostMbar: Int = 0,
    val atmMbar: Int = 0,
    val coolantTemp: Double = 0.0,
    val fuelTemp: Double = 0.0,
    val isDtiMode: Boolean = false
)

object RenaultDecoder {

    val dtcDict = mapOf(
        "1801" to "DF001 (P0115) - Цепь датчика температуры ОЖ (ДТОЖ)",
        "1802" to "DF002 (P0110) - Датчик температуры воздуха / ход иглы форсунки №3 (dTi)",
        "1803" to "DF003 (P0180) - Цепь датчика температуры топлива",
        "1804" to "DF004 (P0235) - Датчик наддува / клапан опережения впрыска ТНВД (dTi)",
        "1805" to "DF005 (P0105) - Цепь датчика атмосферного давления",
        "1806" to "DF012 (P0100) - Цепь расходомера воздуха (ДМРВ)",
        "1807" to "DF013 - Потенциометр педали газа (дорожка 1)",
        "1808" to "DF014 - Потенциометр педали газа (дорожка 2)",
        "1809" to "DF015 - Датчик скорости автомобиля",
        "180B" to "DF018 (P0380) - Цепь реле свечей накаливания",
        "180C" to "DF019 - Клапан управления наддувом (N75)",
        "1814" to "DF025 (P0400) - Клапан рециркуляции ЕГР (EGR)",
        "1815" to "DF026 (P0251) - Регулятор давления топлива ТНВД (DRV)",
        "181E" to "DF034 - Датчик положения коленвала (ДПКВ)",
        "1826" to "DF038 (P0190) - Датчик давления топлива в рампе",
        "1880" to "DF128 - Цепь датчика температуры ОЖ",
        "1889" to "DF137 (P0191) - Регулирование давления в рампе (СПИРАЛЬКА!)"
    )

    fun extractPayload(cleanResp: String, prefix: String): String {
        val clean = cleanResp.replace(" ", "").uppercase()
        val idx = clean.indexOf(prefix)
        return if (idx == -1 || clean.length <= idx + prefix.length) "" else clean.substring(idx + prefix.length)
    }

    fun u16(hex: String, wordIndex: Int): Int {
        val pos = wordIndex * 4
        return if (hex.length < pos + 4) 0 else hex.substring(pos, pos + 4).toIntOrNull(16) ?: 0
    }

    fun u8(hex: String, byteIndex: Int): Int {
        val pos = byteIndex * 2
        return if (hex.length < pos + 2) 0 else hex.substring(pos, pos + 2).toIntOrNull(16) ?: 0
    }
    fun parseDci(
        prev: SensorReadings,
        volt: String,
        rawB0: String,
        rawB1: String,
        rawB2: String,
        rawB3: String,
        rawAE: String
    ): SensorReadings {
        val b0 = extractPayload(rawB0, "61B0")
        val b1 = extractPayload(rawB1, "61B1")
        val b2 = extractPayload(rawB2, "61B2")
        val b3 = extractPayload(rawB3, "61B3")
        val ae = extractPayload(rawAE, "61AE")

        // Разбираем пакет 61B2 ТОЛЬКО если он пришел целиком (не менее 44 символов = 22 байта)
        val hasFullB2 = b2.length >= 44
        val rpm = if (hasFullB2) u16(b2, 6) else prev.rpm
        val boost = if (hasFullB2) u16(b2, 0) / 3 else prev.boostMbar
        val atm = if (hasFullB2) u16(b2, 10) / 3 else prev.atmMbar

        // Давление в рампе (61B3)
        val rail = if (b3.length >= 16) u16(b3, 0) / 10 else prev.railBar

        // Цикловая подача топлива (61B1)
        val inj = if (b1.length >= 16) u16(b1, 2) / 100.0 else prev.injMg

        // Расход воздуха ДМРВ (61B0)
        val maf = if (b0.length >= 28) (u16(b0, 6) / 2.5).toInt() else prev.mafMg

        // Температуры (61AE): Слово 0 = ОЖ, Слово 1 = Топливо (Слово 2 = Воздух на впуске)
        val hasFullAE = ae.length >= 12
        val tCool = if (hasFullAE) (u16(ae, 0) * 0.1) - 40.0 else prev.coolantTemp
        val tFuel = if (hasFullAE) (u16(ae, 1) * 0.1) - 40.0 else prev.fuelTemp

        return SensorReadings(
            rpm = rpm,
            voltage = volt.ifEmpty { prev.voltage },
            mafMg = maf,
            railBar = rail,
            injMg = inj,
            boostMbar = boost,
            atmMbar = atm,
            coolantTemp = tCool,
            fuelTemp = tFuel,
            isDtiMode = false
        )
    }


    fun parseDti(prev: SensorReadings, volt: String, raw01: String): SensorReadings {
        val d = extractPayload(raw01, "6101")
        if (d.length < 16) return prev.copy(voltage = volt.ifEmpty { prev.voltage }, isDtiMode = true)

        return SensorReadings(
            rpm = u16(d, 0) / 4,
            voltage = volt.ifEmpty { prev.voltage },
            mafMg = 0,
            railBar = 0,
            injMg = u16(d, 3) / 100.0,
            boostMbar = u16(d, 2),
            atmMbar = 1000,
            coolantTemp = (u8(d, 2) - 40).toDouble(),
            fuelTemp = (u8(d, 3) - 40).toDouble(),
            isDtiMode = true
        )
    }

    fun decodeStatus(status: Int): String {
        val flags = mutableListOf<String>()
        if ((status and 0x80) != 0 || (status and 0x20) != 0) flags.add("АКТИВНАЯ")
        else flags.add("СОХРАНЕННАЯ")
        if ((status and 0x40) != 0 || (status and 0x10) != 0) flags.add("ЛАМПА ПРИБОРКИ!")
        return flags.joinToString(" | ")
    }
}
