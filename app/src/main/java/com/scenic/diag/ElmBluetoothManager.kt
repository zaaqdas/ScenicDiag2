package com.scenic.diag

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.util.UUID

class ElmBluetoothManager(
    private val btAdapter: BluetoothAdapter?,
    private val onLog: (String) -> Unit
) {
    private var socket: BluetoothSocket? = null
    private var inStream: InputStream? = null
    private var outStream: OutputStream? = null

    @Volatile
    var isConnected: Boolean = false
        private set
    var activeProfile: CarProfile = CarProfile.SCENIC_DCI_2001
        private set
    var ecuAddr: String = "7A"
        private set
    var activeSessionCmd: String = "10C0"
        private set
    var isStandardObd: Boolean = false
        private set

    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> {
        val list = mutableListOf<BluetoothDevice>()
        if (btAdapter == null || !btAdapter.isEnabled) {
            onLog("ОШИБКА: Bluetooth выключен на телефоне!")
            return list
        }
        try {
            btAdapter.bondedDevices?.let { list.addAll(it) }
        } catch (e: SecurityException) {
            onLog("Нет прав BT: ${e.message}")
        }
        if (list.isEmpty()) {
            try {
                list.add(btAdapter.getRemoteDevice("00:10:CC:4F:36:03"))
            } catch (_: Exception) {}
        }
        return list
    }

    @SuppressLint("MissingPermission")
    fun connectAndInit(device: BluetoothDevice, profile: CarProfile): Pair<Boolean, String> {
        disconnect()
        Thread.sleep(350)
        isStandardObd = false

        try {
            btAdapter?.cancelDiscovery()
            onLog("BT соединение с ${device.name ?: "ELM327"}...")

            socket = try {
                device.createRfcommSocketToServiceRecord(sppUuid).also { it.connect() }
            } catch (e: Exception) {
                onLog("Резервный канал RFCOMM(1)...")
                try { socket?.close() } catch (_: Exception) {}
                val fb = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
                fb.connect()
                fb
            }

            inStream = socket?.inputStream
            outStream = socket?.outputStream

            val atz = sendCmd("ATZ", 2200)
            onLog("Сканер: $atz")
            if (atz.isEmpty() || atz == "ERR") {
                onLog("ELM327 не ответил! Передерните адаптер.")
                disconnect()
                return Pair(false, "")
            }

            // Ускоренные настройки ELM327 (ATAT2 = агрессивный таймер, ATST0A = быстрый таймаут 40мс)
            listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAL", "ATAT1", "ATST32").forEach { sendCmd(it, 250) }
            val volt = sendCmd("ATRV", 500)
            onLog("Бортсеть: $volt | Профиль: ${profile.title}")

            val ok = when (profile) {
                CarProfile.SCENIC_DCI_2001 -> initDci()
                CarProfile.SCENIC_DTI_1999 -> initDti()
                CarProfile.AUTO_UNIVERSAL -> initDci() || initDti() || initObd2()
            }

            if (ok) {
                isConnected = true
                activeProfile = profile
                return Pair(true, volt)
            }

            onLog("ЭБУ не ответил. Проверьте зажигание (положение II).")
            disconnect()
            return Pair(false, volt)
        } catch (e: Exception) {
            val err = if (e is InvocationTargetException) e.targetException?.message else e.message
            onLog("Сбой BT: ${err ?: e.javaClass.simpleName}")
            disconnect()
            return Pair(false, "")
        }
    }
    private fun initDci(): Boolean {
        for (attempt in 1..2) {
            if (attempt == 2) {
                onLog("Пауза 5.5 сек (сброс таймера P3max ЭБУ)...")
                sendCmd("ATPC", 250)
                Thread.sleep(5500)
            }
            onLog("Попытка dCi #$attempt (ATSP5, 7A)...")
            sendCmd("ATSP5", 400)
            sendCmd("ATSH 82 7A F1", 250)
            for (sess in listOf("10C0", "1081")) {
                val resp = sendCmd(sess, 2600)
                if (resp.contains("50")) {
                    ecuAddr = "7A"
                    activeSessionCmd = sess
                    onLog("УСПЕХ! ЭБУ 1.9 dCi (EDC15C3) на связи.")
                    return true
                }
            }
        }
        return false
    }

    private fun initDti(): Boolean {
        for (addr in listOf("7A", "10")) {
            onLog("Поиск 1.9 dTi 1999 (ATSP4 5-Baud, адрес $addr)...")
            sendCmd("ATPC", 250)
            sendCmd("ATSP4", 400)
            sendCmd("ATIIA $addr", 250)
            sendCmd("ATSH 82 $addr F1", 250)
            val resp = sendCmd("10C0", 4000)
            if (resp.contains("50") || resp.contains("C1")) {
                ecuAddr = addr
                activeSessionCmd = "10C0"
                onLog("УСПЕХ! ЭБУ 1.9 dTi (MSA15.5, $addr) на связи.")
                return true
            }
        }
        return false
    }

    private fun initObd2(): Boolean {
        onLog("Пробуем стандартный OBD2 (ATSP0)...")
        sendCmd("ATPC", 250)
        sendCmd("ATSP0", 400)
        val resp = sendCmd("0100", 3500)
        if (resp.contains("4100")) {
            isStandardObd = true
            onLog("УСПЕХ! Стандартный OBD2 протокол найден.")
            return true
        }
        return false
    }

    @Synchronized
    fun sendFast(cmd: String, timeoutMs: Long = 350): String {
        if (!isConnected) return ""
        return sendCmd(cmd, timeoutMs)
    }

    @Synchronized
    fun sendKwp(hexPayload: String, timeoutMs: Long = 1000): String {
        if (!isConnected) return ""
        val clean = hexPayload.replace(" ", "").uppercase()
        if (!isStandardObd) {
            val byteLen = clean.length / 2
            val fmtByte = String.format("%02X", 0x80 + byteLen)
            sendCmd("ATSH $fmtByte $ecuAddr F1", 100)
        }
        return sendCmd(clean, timeoutMs)
    }

    @Synchronized
    fun sendCmd(cmd: String, timeoutMs: Long = 1200): String {
        val out = outStream ?: return ""
        val inp = inStream ?: return ""
        return try {
            while (inp.available() > 0) inp.read()
            out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
            out.flush()
            val sb = StringBuilder()
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < timeoutMs) {
                if (inp.available() > 0) {
                    val ch = inp.read().toChar()
                    if (ch == '>') break
                    if (ch != '\r' && ch != '\n') sb.append(ch)
                    else if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                } else {
                    Thread.sleep(10)
                }
            }
            sb.toString().trim()
        } catch (e: Exception) {
            "ERR"
        }
    }

    fun disconnect() {
        val was = isConnected
        isConnected = false
        isStandardObd = false
        if (was) {
            try { sendCmd("ATPC", 200) } catch (_: Exception) {}
        }
        try { inStream?.close() } catch (_: Exception) {}
        try { outStream?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        inStream = null
        outStream = null
        socket = null
    }
}
