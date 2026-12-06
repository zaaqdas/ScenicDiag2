package com.scenic.diag

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatusBadge: TextView
    private lateinit var spinnerProfile: Spinner
    private lateinit var spinnerDevices: Spinner
    private lateinit var btnConnect: Button
    private lateinit var btnLive: Button
    private lateinit var btnReadDtc: Button
    private lateinit var btnClearDtc: Button
    private lateinit var btnScanNew: Button

    private lateinit var tvRpm: TextView
    private lateinit var tvVolt: TextView
    private lateinit var tvRail: TextView
    private lateinit var tvInj: TextView
    private lateinit var tvBoost: TextView
    private lateinit var tvAtm: TextView
    private lateinit var tvTempCoolant: TextView
    private lateinit var tvTempFuel: TextView

    private lateinit var tvLog: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var etCmd: EditText
    private lateinit var btnSend: Button

    private lateinit var elmManager: ElmBluetoothManager
    private val deviceList = mutableListOf<BluetoothDevice>()
    private val profiles = CarProfile.values().toList()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var isLive = false
    @Volatile
    private var isBusy = false
    private var lastAlertTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            setContentView(R.layout.activity_main)

            val rootView = findViewById<View>(R.id.mainRoot)
            ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
                val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                view.setPadding(sysBars.left + 16, sysBars.top + 12, sysBars.right + 16, sysBars.bottom + 12)
                insets
            }

            initViews()
            setupProfileSpinner()

            val btManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
            elmManager = ElmBluetoothManager(btManager.adapter) { msg -> log(msg) }
            AppSession.elm = elmManager

            requestBtPermissions()
            setupListeners()
            tvStatusBadge.setOnClickListener {
                requestBtPermissions()
                fillSpinner()
                Toast.makeText(this, "Список Bluetooth обновлен", Toast.LENGTH_SHORT).show()
            }

        } catch (e: Exception) {
            val errView = TextView(this).apply {
                text = "ОШИБКА ЗАПУСКА:\n${e.stackTraceToString()}"
                setTextColor(Color.RED)
                setPadding(24, 48, 24, 24)
                textSize = 12f
            }
            setContentView(errView)
        }
    }

    private fun initViews() {
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        spinnerProfile = findViewById(R.id.spinnerProfile)
        spinnerDevices = findViewById(R.id.spinnerDevices)
        btnConnect = findViewById(R.id.btnConnect)
        btnLive = findViewById(R.id.btnLive)
        btnReadDtc = findViewById(R.id.btnReadDtc)
        btnClearDtc = findViewById(R.id.btnClearDtc)
        btnScanNew = findViewById(R.id.btnScanNew)

        tvRpm = findViewById(R.id.tvRpm)
        tvVolt = findViewById(R.id.tvVolt)
        tvRail = findViewById(R.id.tvRail)
        tvInj = findViewById(R.id.tvInj)
        tvBoost = findViewById(R.id.tvBoost)
        tvAtm = findViewById(R.id.tvAtm)
        tvTempCoolant = findViewById(R.id.tvTempCoolant)
        tvTempFuel = findViewById(R.id.tvTempFuel)

        tvLog = findViewById(R.id.tvLog)
        scrollLog = findViewById(R.id.scrollLog)
        etCmd = findViewById(R.id.etCmd)
        btnSend = findViewById(R.id.btnSend)
    }

    private fun createWhiteSpinnerAdapter(items: List<String>): ArrayAdapter<String> {
        return object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.setTextColor(Color.parseColor("#F8FAFC"))
                v.textSize = 13f
                v.setSingleLine(true)
                return v
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getDropDownView(position, convertView, parent) as TextView
                v.setTextColor(Color.parseColor("#F8FAFC"))
                v.setBackgroundColor(Color.parseColor("#1E293B"))
                v.setPadding(24, 24, 24, 24)
                return v
            }
        }
    }

    private fun setupProfileSpinner() {
        spinnerProfile.adapter = createWhiteSpinnerAdapter(profiles.map { it.title })
    }
    private fun setupListeners() {
        findViewById<Button>(R.id.btnOpenBlocks).setOnClickListener {
            if (isLive) toggleLive()
            startActivity(Intent(this, BlocksActivity::class.java))
        }

        btnConnect.setOnClickListener {
            if (!elmManager.isConnected) startConnect() else stopConnect()
        }
        btnLive.setOnClickListener { toggleLive() }
        btnReadDtc.setOnClickListener { readDtc() }
        btnClearDtc.setOnClickListener { confirmClearDtc() }
        btnScanNew.setOnClickListener { runUniversalDiscovery() }
        tvLog.setOnClickListener { copyLogToClipboard() }

        btnSend.setOnClickListener {
            val cmd = etCmd.text.toString().trim().uppercase()
            if (cmd.isEmpty()) return@setOnClickListener
            etCmd.setText("")
            log("> $cmd")
            executor.execute {
                val resp = if (cmd.startsWith("AT")) elmManager.sendCmd(cmd, 1500) else elmManager.sendKwp(cmd, 1500)
                log("< $resp")
            }
        }
    }

    private fun requestBtPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                perms.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)

        if (perms.isNotEmpty()) ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        else fillSpinner()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) fillSpinner()
    }

    @SuppressLint("MissingPermission")
    private fun fillSpinner() {
        deviceList.clear()
        val paired = elmManager.getPairedDevices()
        deviceList.addAll(paired)

        val names = mutableListOf<String>()
        var selIdx = 0
        deviceList.forEachIndexed { idx, dev ->
            val devName = try { dev.name } catch (_: Exception) { null } ?: "ELM327"
            names.add("$devName (${dev.address})")
            if (dev.address == "00:10:CC:4F:36:03" || devName.contains("OBD", true)) selIdx = idx
        }

        if (names.isEmpty()) {
            names.add("Нет BT (нажмите для поиска / проверьте права)")
        }
        spinnerDevices.adapter = createWhiteSpinnerAdapter(names)
        if (deviceList.isNotEmpty()) spinnerDevices.setSelection(selIdx)
    }

    private fun showWaitCountdown(label: String, seconds: Int) {
        Thread {
            for (sec in seconds downTo 1) {
                mainHandler.post {
                    tvStatusBadge.text = "⏳ $label $sec..."
                    tvStatusBadge.setBackgroundColor(Color.parseColor("#B45309"))
                    tvStatusBadge.setTextColor(Color.WHITE)
                }
                Thread.sleep(1000)
            }
            mainHandler.post {
                if (elmManager.isConnected) {
                    tvStatusBadge.text = "● ONLINE"
                    tvStatusBadge.setBackgroundColor(Color.parseColor("#065F46"))
                    tvStatusBadge.setTextColor(Color.parseColor("#34D399"))
                } else {
                    tvStatusBadge.text = "● ОТКЛ"
                    tvStatusBadge.setBackgroundColor(Color.parseColor("#334155"))
                    tvStatusBadge.setTextColor(Color.parseColor("#94A3B8"))
                }
            }
        }.start()
    }

    private fun startConnect() {
        if (deviceList.isEmpty() || isBusy) return
        val dev = deviceList[spinnerDevices.selectedItemPosition]
        val prof = profiles[spinnerProfile.selectedItemPosition]

        isBusy = true
        btnConnect.isEnabled = false
        showWaitCountdown("Ждите", 4)

        executor.execute {
            try {
                val (ok, volt) = elmManager.connectAndInit(dev, prof)
                mainHandler.post {
                    btnConnect.isEnabled = true
                    if (ok) {
                        tvStatusBadge.text = "● ONLINE"
                        tvStatusBadge.setBackgroundColor(Color.parseColor("#065F46"))
                        tvStatusBadge.setTextColor(Color.parseColor("#34D399"))
                        btnConnect.text = "Откл"
                        btnConnect.setBackgroundColor(Color.parseColor("#DC2626"))
                        tvVolt.text = "АКБ: ${volt.replace("V", "", true).trim()} В"
                        setControlsEnabled(true)
                        startKeepAlive()
                    } else {
                        tvStatusBadge.text = "● ОШИБКА"
                        tvStatusBadge.setBackgroundColor(Color.parseColor("#7F1D1D"))
                        tvStatusBadge.setTextColor(Color.parseColor("#FCA5A5"))
                    }
                }
            } finally {
                isBusy = false
            }
        }
    }

    private fun stopConnect() {
        isLive = false
        btnLive.text = "Живой опрос"
        btnLive.setBackgroundColor(Color.parseColor("#10B981"))
        elmManager.disconnect()
        tvStatusBadge.text = "● ОТКЛ"
        tvStatusBadge.setBackgroundColor(Color.parseColor("#334155"))
        tvStatusBadge.setTextColor(Color.parseColor("#94A3B8"))
        btnConnect.text = "Подключить"
        btnConnect.setBackgroundColor(Color.parseColor("#0284C7"))
        setControlsEnabled(false)
        log("Отключено от адаптера.")
    }

    private fun setControlsEnabled(enabled: Boolean) {
        btnLive.isEnabled = enabled
        btnReadDtc.isEnabled = enabled
        btnClearDtc.isEnabled = enabled
        btnScanNew.isEnabled = enabled
    }

    private fun startKeepAlive() {
        Thread {
            while (elmManager.isConnected) {
                try {
                    Thread.sleep(2500)
                    if (elmManager.isConnected && !isLive && !isBusy) {
                        if (elmManager.isStandardObd) elmManager.sendFast("0100", 300)
                        else elmManager.sendKwp("3E", 300)
                    }
                } catch (_: Exception) {}
            }
        }.start()
    }
    private fun toggleLive() {
        if (!elmManager.isConnected) return
        isLive = !isLive
        btnLive.text = if (isLive) "Стоп" else "Живой опрос"
        btnLive.setBackgroundColor(Color.parseColor(if (isLive) "#F59E0B" else "#10B981"))

        if (isLive) {
            isBusy = true
            executor.execute {
                try {
                    if (!elmManager.isStandardObd) {
                        elmManager.sendKwp(elmManager.activeSessionCmd, 600)
                        Thread.sleep(60)
                        elmManager.sendFast("ATSH 82 ${elmManager.ecuAddr} F1", 200)
                        Thread.sleep(50)
                    }

                    var cycle = 0
                    var emptyStreak = 0
                    var cachedVolt = "---"
                    var cachedAE = ""
                    var lastReadings = SensorReadings()

                    while (isLive && elmManager.isConnected) {
                        if (cycle % 8 == 0) {
                            cachedVolt = elmManager.sendFast("ATRV", 250).replace("V", "", true).trim()
                            Thread.sleep(50)
                            if (!elmManager.isStandardObd) {
                                elmManager.sendFast("ATSH 82 ${elmManager.ecuAddr} F1", 150)
                                Thread.sleep(40)
                                if (elmManager.activeProfile == CarProfile.SCENIC_DCI_2001 ||
                                    (elmManager.activeProfile == CarProfile.AUTO_UNIVERSAL && elmManager.ecuAddr == "7A")
                                ) {
                                    cachedAE = elmManager.sendFast("21AE", 450)
                                    Thread.sleep(50)
                                }
                            }
                        }

                        if (elmManager.isStandardObd) {
                            val r0C = RenaultDecoder.extractPayload(elmManager.sendFast("010C", 300), "410C")
                            Thread.sleep(40)
                            val r05 = RenaultDecoder.extractPayload(elmManager.sendFast("0105", 300), "4105")
                            Thread.sleep(40)
                            val r0B = RenaultDecoder.extractPayload(elmManager.sendFast("010B", 300), "410B")
                            Thread.sleep(40)
                            val r10 = RenaultDecoder.extractPayload(elmManager.sendFast("0110", 300), "4110")

                            lastReadings = SensorReadings(
                                rpm = if (r0C.length >= 4) RenaultDecoder.u16(r0C, 0) / 4 else lastReadings.rpm,
                                voltage = cachedVolt.ifEmpty { lastReadings.voltage },
                                mafMg = if (r10.length >= 4) RenaultDecoder.u16(r10, 0) / 100 else lastReadings.mafMg,
                                boostMbar = if (r0B.length >= 2) RenaultDecoder.u8(r0B, 0) * 10 else lastReadings.boostMbar,
                                coolantTemp = if (r05.length >= 2) (RenaultDecoder.u8(r05, 0) - 40).toDouble() else lastReadings.coolantTemp
                            )
                        } else if (elmManager.activeProfile == CarProfile.SCENIC_DTI_1999) {
                            val r01 = elmManager.sendFast("2101", 450)
                            lastReadings = RenaultDecoder.parseDti(lastReadings, cachedVolt, r01)
                        } else {
                            val rB2 = elmManager.sendFast("21B2", 450)
                            Thread.sleep(55)
                            val rB3 = elmManager.sendFast("21B3", 450)
                            Thread.sleep(55)
                            val rB1 = elmManager.sendFast("21B1", 450)
                            Thread.sleep(55)
                            val rB0 = elmManager.sendFast("21B0", 450)

                            if (!rB2.contains("61B2")) {
                                emptyStreak++
                                if (emptyStreak >= 3) {
                                    emptyStreak = 0
                                    showWaitCountdown("Ждите", 2)
                                    elmManager.sendKwp(elmManager.activeSessionCmd, 600)
                                    Thread.sleep(50)
                                    elmManager.sendFast("ATSH 82 ${elmManager.ecuAddr} F1", 150)
                                }
                            } else {
                                emptyStreak = 0
                            }

                            lastReadings = RenaultDecoder.parseDci(lastReadings, cachedVolt, rB0, rB1, rB2, rB3, cachedAE)
                        }

                        updateDashboardCards(lastReadings)
                        cycle++
                        Thread.sleep(70)
                    }
                } finally {
                    isBusy = false
                }
            }
        }
    }

    private fun updateDashboardCards(r: SensorReadings) {
        mainHandler.post {
            tvRpm.text = "${r.rpm} об/м"
            if (r.mafMg > 0) {
                tvVolt.text = "АКБ:${r.voltage}V | ДМРВ:${r.mafMg}"
                val mafColor = if (r.rpm > 1800 && r.mafMg < 600) "#FBBF24" else "#38BDF8"
                tvVolt.setTextColor(Color.parseColor(mafColor))
            } else {
                tvVolt.text = "АКБ: ${r.voltage} В"
                tvVolt.setTextColor(Color.parseColor("#E2E8F0"))
            }

            if (r.isDtiMode) {
                tvRail.text = "ТНВД VP37"
                tvRail.setTextColor(Color.parseColor("#94A3B8"))
            } else {
                tvRail.text = "${r.railBar} бар"
                tvRail.setTextColor(Color.parseColor(if (r.railBar in 230..1350 || r.rpm == 0) "#34D399" else "#F87171"))
            }
            tvInj.text = String.format(Locale.US, "Подача: %.2f мг/ц", r.injMg)

            tvBoost.text = "${r.boostMbar} мбар"
            tvAtm.text = "Цель: ${r.boostTargetMbar} мбар"

            tvTempCoolant.text = String.format(Locale.US, "ОЖ: %.1f °C", r.coolantTemp)
            tvTempCoolant.setTextColor(
                Color.parseColor(if (r.coolantTemp > 102.0) "#EF4444" else if (r.coolantTemp > 75.0) "#34D399" else "#38BDF8")
            )
            tvTempFuel.text = String.format(Locale.US, "Топл:%.0f° | Воз:%.1f°", r.fuelTemp, r.airTemp)

            val isOverheat = r.coolantTemp > 102.0
            val isRailLow = !r.isDtiMode && r.rpm > 600 && r.railBar in 1..195
            if ((isOverheat || isRailLow) && System.currentTimeMillis() - lastAlertTime > 5000L) {
                lastAlertTime = System.currentTimeMillis()
                try {
                    val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 90)
                    tg.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350)
                } catch (_: Exception) {}
            }
        }
    }

    private fun readDtc() {
        if (isLive) toggleLive()
        executor.execute {
            isBusy = true
            try {
                log("--- Чтение ошибок и стоп-кадра (${elmManager.activeProfile.title}) ---")
                if (elmManager.isStandardObd) {
                    val resp = elmManager.sendFast("03", 800)
                    log("OBD2 Mode 03 -> $resp")
                    return@execute
                }

                val resp = elmManager.sendKwp("17FF00", 900).replace(" ", "").uppercase()
                val lines = RenaultDiagnosticsData.parseDtcResponse(resp, "ENGINE")
                lines.forEach { log(it) }

                val idx = resp.indexOf("57")
                if (idx != -1 && resp.length >= idx + 4) {
                    val count = resp.substring(idx + 2, idx + 4).toIntOrNull(16) ?: 0
                    var pos = idx + 4
                    for (i in 0 until count) {
                        if (resp.length >= pos + 6) {
                            val code = resp.substring(pos, pos + 4)
                            Thread.sleep(60)
                            val ff = RenaultDiagnosticsData.readFreezeFrame(elmManager, code)
                            log("   ↳ $ff")
                            pos += 6
                        }
                    }
                }
            } finally {
                isBusy = false
            }
        }
    }

    private fun confirmClearDtc() {
        AlertDialog.Builder(this)
            .setTitle("Сброс ошибок ЭБУ")
            .setMessage("Очистить сохраненные ошибки из памяти ЭБУ?")
            .setPositiveButton("Сбросить") { _, _ ->
                if (isLive) toggleLive()
                executor.execute {
                    isBusy = true
                    try {
                        val resp = if (elmManager.isStandardObd) elmManager.sendFast("04", 1000)
                        else elmManager.sendKwp("14FF00", 1000)
                        log("Сброс ошибок -> $resp")
                    } finally {
                        isBusy = false
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }    private fun runUniversalDiscovery() {
        if (isLive) toggleLive()
        if (!elmManager.isConnected || isBusy) return
        isBusy = true
        btnScanNew.isEnabled = false
        showWaitCountdown("Скан", 15)

        executor.execute {
            try {
                log("\n=== СКАН НОВОГО АВТО (${elmManager.activeProfile.title}) ===")
                if (elmManager.isStandardObd) {
                    for (pid in listOf("0100", "0105", "010B", "010C", "010D", "010F", "0110", "0111", "0142")) {
                        val r = elmManager.sendFast(pid, 350)
                        if (r.contains("41")) log("[OBD] $pid -> $r")
                    }
                } else {
                    elmManager.sendKwp(elmManager.activeSessionCmd, 600)
                    Thread.sleep(60)
                    elmManager.sendFast("ATSH 82 ${elmManager.ecuAddr} F1", 200)
                    Thread.sleep(50)

                    val ranges = (0x01..0x3F).toList() + (0x80..0xDF).toList()
                    for (pid in ranges) {
                        if (!elmManager.isConnected) break
                        val hexPid = String.format("%02X", pid)
                        val clean = elmManager.sendFast("21$hexPid", 380).replace(" ", "").uppercase()
                        if (clean.contains("61$hexPid")) {
                            log("[KWP] 21$hexPid -> $clean")
                        }
                        Thread.sleep(30)
                    }
                }
                log("=== СКАН ЗАВЕРШЕН (нажмите на лог для копирования) ===")
                mainHandler.post { copyLogToClipboard() }
            } finally {
                isBusy = false
                mainHandler.post { btnScanNew.isEnabled = true }
            }
        }
    }

    private fun copyLogToClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ScenicDiagLog", tvLog.text.toString()))
        Toast.makeText(this, "Лог скопирован в буфер!", Toast.LENGTH_SHORT).show()
    }

    private fun log(msg: String) {
        mainHandler.post {
            tvLog.append("$msg\n")
            scrollLog.post { scrollLog.fullScroll(View.FOCUS_DOWN) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isLive = false
        elmManager.disconnect()
        executor.shutdown()
    }
}
