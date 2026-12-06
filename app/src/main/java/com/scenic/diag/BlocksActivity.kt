package com.scenic.diag

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.concurrent.Executors

class BlocksActivity : AppCompatActivity() {

    private lateinit var tvBlockTitle: TextView
    private lateinit var containerBlockRows: LinearLayout
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeBlock: EcuBlockType? = null
    @Volatile
    private var activeJsonFile: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_blocks)

        val root = findViewById<View>(R.id.blocksRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left + 16, bars.top + 12, bars.right + 16, bars.bottom + 12)
            insets
        }

        tvBlockTitle = findViewById(R.id.tvBlockTitle)
        containerBlockRows = findViewById(R.id.containerBlockRows)

        findViewById<Button>(R.id.btnBackMain).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnBlockFuel).setOnClickListener {
            selectEngineBlock(EcuBlockType.FUEL_INJECTORS)
        }
        findViewById<Button>(R.id.btnBlockTurbo).setOnClickListener {
            selectEngineBlock(EcuBlockType.TURBO_MAF_EGR)
        }
        findViewById<Button>(R.id.btnBlockStart).setOnClickListener {
            selectEngineBlock(EcuBlockType.START_PEDALS)
        }
        findViewById<Button>(R.id.btnBlockOther).setOnClickListener {
            activeBlock = null
            activeJsonFile = null
            tvBlockTitle.text = "Тесты Clip (30xx) и ЭБУ"
            showTestsAndOtherEcusMenu()
        }

        selectEngineBlock(EcuBlockType.FUEL_INJECTORS)
    }

    private fun selectEngineBlock(block: EcuBlockType) {
        activeJsonFile = null
        val elm = AppSession.elm
        if (elm == null || !elm.isConnected) {
            tvBlockTitle.text = "Нет связи с авто!"
            renderRows(listOf(BlockParamRow("Статус", "ЭБУ отключен", "Вернитесь на Приборку и нажмите Подключить", true)))
            return
        }

        val wasStopped = (activeBlock == null)
        activeBlock = block
        tvBlockTitle.text = block.title

        if (wasStopped) {
            executor.execute {
                elm.sendFast("ATSH 82 ${elm.ecuAddr} F1", 150)
                Thread.sleep(50)
                while (activeBlock != null && elm.isConnected) {
                    val current = activeBlock ?: break
                    val rows = EcuBlocksManager.readEngineBlock(elm, current)
                    mainHandler.post { renderRows(rows) }
                    Thread.sleep(250)
                }
            }
        }
    }

    private fun showTestsAndOtherEcusMenu() {
        containerBlockRows.removeAllViews()

        val btnDdtJson = Button(this).apply {
            text = "📂 Читать параметры из базы DDT2000 (JSON)"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.parseColor("#0F172A"))
            setBackgroundColor(Color.parseColor("#38BDF8"))
            setPadding(24, 22, 24, 22)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 16) }

            setOnClickListener { openDdtJsonSelector() }
        }
        containerBlockRows.addView(btnDdtJson)

        val headerTests = TextView(this).apply {
            text = "ЗАВОДСКИЕ ТЕСТЫ CLIP (ЗАЖИГАНИЕ ВКЛ, МОТОР ЗАГЛУШЕН)"
            setTextColor(Color.parseColor("#FBBF24"))
            textSize = 11f
            setPadding(4, 4, 4, 12)
        }
        containerBlockRows.addView(headerTests)

        val actuatorTests = listOf(
            "AC038: Вентилятор радиатора (1-я скорость)" to "30D40003",
            "AC039: Вентилятор радиатора (2-я скорость)" to "30D50003",
            "AC037: Реле свечей накаливания" to "30D90005",
            "AC036: Клапан ЕГР (EGR)" to "30D20010",
            "AC004: Клапан управления турбиной (N75)" to "30E70010",
            "AC035: Регулятор давления ТНВД (DRV)" to "30EA0010",
            "AC034: Подкачивающий насос в баке" to "30E80005",
            "AC063: Подогреватель ОЖ №1 (Термоплунжер)" to "30E00002",
            "AC064: Подогреватель ОЖ №2 (Термоплунжер)" to "30E10002",
            "AC031: Подогреватель ОЖ №3 (Термоплунжер)" to "30DC0002",
            "AC067: Заслонка впуска (глушилка)" to "30EC0003"
        )

        for ((testName, fullCmd) in actuatorTests) {
            val btn = Button(this).apply {
                text = testName
                textSize = 13f
                isAllCaps = false
                setTextColor(Color.parseColor("#F8FAFC"))
                setBackgroundColor(Color.parseColor("#0F766E"))
                setPadding(24, 18, 24, 18)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 10) }

                setOnClickListener {
                    val elm = AppSession.elm ?: return@setOnClickListener
                    text = "Выполняем: $testName..."
                    isEnabled = false
                    executor.execute {
                        val res = EcuBlocksManager.runActuatorTest(elm, testName, fullCmd)
                        mainHandler.post {
                            text = res
                            isEnabled = true
                        }
                    }
                }
            }
            containerBlockRows.addView(btn)
        }
        val headerEcus = TextView(this).apply {
            text = "ЧТЕНИЕ И РАСШИФРОВКА ОШИБОК ДРУГИХ БЛОКОВ"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11f
            setPadding(4, 16, 4, 12)
        }
        containerBlockRows.addView(headerEcus)

        val ecus = listOf(
            Triple("АБС / Тормозная система (ABS)", "01", "ABS"),
            Triple("Подушки безопасности (Airbag)", "2C", "AIRBAG"),
            Triple("Центральный блок кузова (UCH / ЦКБС)", "26", "UCH")
        )

        for ((name, addr, category) in ecus) {
            val btn = Button(this).apply {
                text = "Опросить: $name [адрес $addr]"
                textSize = 13f
                isAllCaps = false
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#1E293B"))
                setPadding(24, 18, 24, 18)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 10) }

                setOnClickListener {
                    val elm = AppSession.elm ?: return@setOnClickListener
                    text = "Сканируем $name..."
                    isEnabled = false
                    executor.execute {
                        val res = EcuBlocksManager.scanSecondaryEcu(elm, name, addr, category)
                        mainHandler.post {
                            text = res
                            isEnabled = true
                        }
                    }
                }
            }
            containerBlockRows.addView(btn)
        }
    }

    private fun openDdtJsonSelector() {
        val jsonFiles = assets.list("")?.filter { it.endsWith(".json", ignoreCase = true) } ?: emptyList()
        if (jsonFiles.isEmpty()) {
            tvBlockTitle.text = "Папка assets пуста"
            renderRows(listOf(BlockParamRow("Ошибка", "Нет .json файлов", "Положите файл из V5ecu в app/src/main/assets", true)))
            return
        }
        if (jsonFiles.size == 1) {
            startDdtJsonLive(jsonFiles[0])
        } else {
            AlertDialog.Builder(this)
                .setTitle("Выберите файл ЭБУ (DDT2000)")
                .setItems(jsonFiles.toTypedArray()) { _, which ->
                    startDdtJsonLive(jsonFiles[which])
                }
                .show()
        }
    }

    private fun startDdtJsonLive(fileName: String) {
        val elm = AppSession.elm
        if (elm == null || !elm.isConnected) {
            tvBlockTitle.text = "Нет связи с авто!"
            return
        }

        val params = DdtJsonParser.loadParametersFromAsset(this, fileName)
        if (params.isEmpty()) {
            tvBlockTitle.text = "Нет читаемых параметров"
            renderRows(listOf(BlockParamRow("Файл: $fileName", "0 параметров", "В файле нет запросов 21xx / 22xx", true)))
            return
        }

        activeBlock = null
        activeJsonFile = fileName
        tvBlockTitle.text = "JSON: ${fileName.removeSuffix(".json")}"

        executor.execute {
            elm.sendFast("ATSH 82 ${elm.ecuAddr} F1", 150)
            Thread.sleep(50)
            while (activeJsonFile == fileName && elm.isConnected) {
                val rows = EcuBlocksManager.readFromDdtJson(elm, params)
                mainHandler.post { renderRows(rows) }
                Thread.sleep(250)
            }
        }
    }

    private fun renderRows(rows: List<BlockParamRow>) {
        containerBlockRows.removeAllViews()
        for (row in rows) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#1E293B"))
                setPadding(20, 14, 20, 14)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 12) }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            val tvName = TextView(this).apply {
                text = row.name
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvVal = TextView(this).apply {
                text = row.value
                setTextColor(Color.parseColor(if (row.isAlert) "#F87171" else "#38BDF8"))
                textSize = 15f
                typeface = android.graphics.Typeface.MONOSPACE
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }

            val tvHint = TextView(this).apply {
                text = row.normHint
                setTextColor(Color.parseColor("#64748B"))
                textSize = 11f
            }

            topRow.addView(tvName)
            topRow.addView(tvVal)
            card.addView(topRow)
            card.addView(tvHint)
            containerBlockRows.addView(card)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeBlock = null
        activeJsonFile = null
        val elm = AppSession.elm
        if (elm != null && elm.isConnected) {
            executor.execute {
                elm.sendFast("ATPC", 200)
                elm.sendFast("ATSP5", 200)
                elm.sendFast("ATSH 82 ${elm.ecuAddr} F1", 150)
                elm.sendFast(elm.activeSessionCmd, 500)
            }
        }
        executor.shutdown()
    }
}
