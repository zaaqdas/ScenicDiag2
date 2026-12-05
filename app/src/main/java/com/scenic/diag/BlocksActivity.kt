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
            tvBlockTitle.text = "Тесты механизмов и ЭБУ кузова"
            showTestsAndOtherEcusMenu()
        }

        selectEngineBlock(EcuBlockType.FUEL_INJECTORS)
    }

    private fun selectEngineBlock(block: EcuBlockType) {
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

        val headerTests = TextView(this).apply {
            text = "ТЕСТЫ МЕХАНИЗМОВ ДВИГАТЕЛЯ (ЗАЖИГАНИЕ ВКЛ, МОТОР ЗАГЛУШЕН)"
            setTextColor(Color.parseColor("#FBBF24"))
            textSize = 11f
            setPadding(4, 4, 4, 12)
        }
        containerBlockRows.addView(headerTests)

        val actuatorTests = listOf(
            "Тест: Вентилятор радиатора (1-я скорость)" to "01",
            "Тест: Вентилятор радиатора (2-я скорость)" to "02",
            "Тест: Реле свечей накаливания" to "03",
            "Тест: Клапан ЕГР (EGR)" to "04",
            "Тест: Клапан управления турбиной (N75)" to "05"
        )

        for ((testName, actId) in actuatorTests) {
            val btn = Button(this).apply {
                text = testName
                textSize = 13f
                isAllCaps = false
                setTextColor(Color.parseColor("#F8FAFC"))
                setBackgroundColor(Color.parseColor("#0F766E"))
                setPadding(24, 20, 24, 20)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 12) }

                setOnClickListener {
                    val elm = AppSession.elm ?: return@setOnClickListener
                    text = "Выполняем: $testName..."
                    isEnabled = false
                    executor.execute {
                        val res = EcuBlocksManager.runActuatorTest(elm, testName, actId)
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
                setPadding(24, 20, 24, 20)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 12) }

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
