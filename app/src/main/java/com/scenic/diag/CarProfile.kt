package com.scenic.diag

enum class CarProfile(val title: String, val protocolHint: String) {
    SCENIC_DCI_2001("Scenic 1 1.9 dCi (2001 EDC15)", "DCI"),
    SCENIC_DTI_1999("Scenic 1 1.9 dTi (1999 MSA15)", "DTI"),
    AUTO_UNIVERSAL("Другое авто (Автопоиск / OBD2)", "AUTO")
}

data class SensorReadings(
    val rpm: Int = 0,
    val voltage: String = "---",
    val mafMg: Int = 0,
    val railBar: Int = 0,
    val injMg: Double = 0.0,
    val boostMbar: Int = 0,
    val boostTargetMbar: Int = 0,
    val coolantTemp: Double = 0.0,
    val fuelTemp: Double = 0.0,
    val airTemp: Double = 0.0,
    val isDtiMode: Boolean = false
)

object RenaultDecoder {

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

        val hasFullB2 = b2.length >= 44
        val rpm = if (hasFullB2) u16(b2, 6) else prev.rpm
        val boost = if (hasFullB2) u16(b2, 0) / 3 else prev.boostMbar
        val boostTarget = if (hasFullB2) u16(b2, 1) / 3 else prev.boostTargetMbar

        val rail = if (b3.length >= 16) u16(b3, 0) / 10 else prev.railBar
        val inj = if (b1.length >= 16) u16(b1, 2) / 100.0 else prev.injMg
        val maf = if (b0.length >= 28) (u16(b0, 6) / 2.5).toInt() else prev.mafMg

        // 61AE: Слово 1 = ОЖ, Слово 0 = Топливо, Слово 4 = Воздух на впуске (-2.3 °C)
        val hasFullAE = ae.length >= 20
        val tCool = if (hasFullAE) (u16(ae, 1) * 0.1) - 40.0 else prev.coolantTemp
        val tFuel = if (hasFullAE) (u16(ae, 0) * 0.1) - 40.0 else prev.fuelTemp
        val tAir = if (hasFullAE) (u16(ae, 4) * 0.1) - 40.0 else prev.airTemp

        return SensorReadings(
            rpm = rpm,
            voltage = volt.ifEmpty { prev.voltage },
            mafMg = maf,
            railBar = rail,
            injMg = inj,
            boostMbar = boost,
            boostTargetMbar = boostTarget,
            coolantTemp = tCool,
            fuelTemp = tFuel,
            airTemp = tAir,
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
            boostTargetMbar = 1000,
            coolantTemp = (u8(d, 2) - 40).toDouble(),
            fuelTemp = (u8(d, 3) - 40).toDouble(),
            airTemp = 0.0,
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
