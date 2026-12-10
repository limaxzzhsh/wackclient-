package com.wack.client

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val MC_PACKAGE = "com.mojang.minecraftpe"
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

// ---------------------------------------------------------------- dados

// (nome na tela, chave salva, ligado por padrão)
val MODULES = listOf(
    Triple("CPS (experimental)", "cps", true),
    Triple("Relógio", "clock", true),
    Triple("Data", "date", false),
    Triple("Tempo de jogo", "playtime", false),
    Triple("Bateria", "battery", true),
    Triple("Temperatura da bateria", "batttemp", false),
    Triple("RAM livre", "ram", false),
    Triple("Armazenamento livre", "storage", false),
    Triple("Ping da internet", "ping", false),
    Triple("Sinal do Wi-Fi", "wifi", false),
    Triple("Mira (crosshair)", "cross", false),
    Triple("Alerta de calor", "heatalert", true),
    Triple("Alerta de bateria baixa", "lowbat", true),
    Triple("Lembrete de pausa", "reminder", false),
    Triple("Manter a tela ligada", "keepon", false),
)

val COLORS = intArrayOf(
    Color.WHITE, Color.rgb(255, 80, 80), Color.rgb(80, 220, 120), Color.rgb(255, 220, 60), Color.rgb(80, 200, 255)
)
val CORNERS = listOf("Esquerda-cima", "Direita-cima", "Esquerda-baixo", "Direita-baixo")
val CROSS_STYLES = listOf("Cruz", "Ponto", "Círculo")
val SIDES = listOf("Esquerda", "Direita")
val CLOCK_FORMATS = listOf("24 horas", "12 horas")

val HUD_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("wack", Context.MODE_PRIVATE)
    fun get(c: Context, key: String, def: Boolean) = sp(c).getBoolean(key, def)
    fun set(c: Context, key: String, v: Boolean) = sp(c).edit().putBoolean(key, v).apply()
    fun getInt(c: Context, key: String, def: Int) = sp(c).getInt(key, def)
    fun setInt(c: Context, key: String, v: Int) = sp(c).edit().putInt(key, v).apply()
    fun clear(c: Context) = sp(c).edit().clear().apply()
}

fun Context.toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

// ---------------------------------------------------------------- otimizador do Minecraft

// Edita o options.txt do Minecraft (configurações de vídeo do próprio jogo) para ganhar FPS.
// Só funciona em Android 10 ou mais antigo (o Android 11+ bloqueia o acesso à pasta do jogo).
object McOptimizer {
    private fun optionsFile() = File(
        Environment.getExternalStorageDirectory(),
        "Android/data/$MC_PACKAGE/files/games/com.mojang/minecraftpe/options.txt"
    )

    private fun hasPermission(c: Context) =
        c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun apply(c: Context): String {
        if (Build.VERSION.SDK_INT >= 30)
            return "Este recurso só funciona no Android 10 ou mais antigo. O seu Android bloqueia o acesso à pasta do jogo."
        if (!hasPermission(c)) {
            (c as? Activity)?.requestPermissions(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 2
            )
            return "Permita o acesso aos arquivos e toque de novo."
        }
        val f = optionsFile()
        if (!f.exists()) return "Não achei o arquivo de configurações do Minecraft. Abra o jogo uma vez e tente de novo."

        // chave(s) possíveis no options.txt -> novo valor
        val wanted = ArrayList<Pair<List<String>, String>>()
        wanted.add(listOf("gfx_viewdistance") to Prefs.getInt(c, "opt_viewdist", 8).toString())
        if (Prefs.get(c, "opt_fancy", true)) wanted.add(listOf("gfx_fancygraphics") to "0")
        if (Prefs.get(c, "opt_sky", true)) wanted.add(listOf("gfx_fancyskies") to "0")
        if (Prefs.get(c, "opt_leaves", true)) wanted.add(listOf("gfx_transparentleaves") to "0")
        if (Prefs.get(c, "opt_light", true)) wanted.add(listOf("gfx_smoothlighting", "gfx_ambientocclusion") to "0")

        return try {
            val bak = File(f.parentFile, "options.txt.wackbak")
            if (!bak.exists()) f.copyTo(bak)

            val lines = f.readLines().toMutableList()
            var applied = 0
            for ((keys, value) in wanted) {
                for (key in keys) {
                    val idx = lines.indexOfFirst { it.substringBefore(":") == key }
                    if (idx >= 0) { lines[idx] = "$key:$value"; applied++; break }
                }
            }
            f.writeText(lines.joinToString("\n") + "\n")
            "Pronto: $applied de ${wanted.size} ajustes aplicados. Abra o Minecraft agora (ele precisa estar fechado)."
        } catch (e: Exception) {
            "Não consegui editar o arquivo do jogo: ${e.message}"
        }
    }

    fun restore(c: Context): String {
        if (Build.VERSION.SDK_INT >= 30) return "Este recurso só funciona no Android 10 ou mais antigo."
        if (!hasPermission(c)) return "Permita o acesso aos arquivos primeiro (toque em Aplicar otimização)."
        val f = optionsFile()
        val bak = File(f.parentFile, "options.txt.wackbak")
        if (!bak.exists()) return "Não existe backup. Você ainda não aplicou a otimização."
        return try { bak.copyTo(f, overwrite = true); "Configurações originais do Minecraft restauradas." }
        catch (e: Exception) { "Não consegui restaurar: ${e.message}" }
    }
}

// ---------------------------------------------------------------- telas de ajustes (usadas no app e dentro do jogo)

object SettingsUi {
    private val RED = Color.rgb(255, 80, 80)
    private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun heading(c: Context, t: String) = TextView(c).apply {
        text = t; setTextColor(RED); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(c, 18), 0, dp(c, 4))
    }

    fun label(c: Context, t: String) = TextView(c).apply {
        text = t; setTextColor(Color.rgb(170, 170, 180)); textSize = 12f
        setPadding(0, dp(c, 8), 0, dp(c, 2))
    }

    fun note(c: Context, t: String) = TextView(c).apply {
        text = t; setTextColor(Color.rgb(150, 150, 160)); textSize = 12f
        setPadding(0, dp(c, 4), 0, dp(c, 4))
    }

    fun toggle(c: Context, box: LinearLayout, title: String, key: String, def: Boolean) {
        box.addView(Switch(c).apply {
            text = title; setTextColor(Color.WHITE); textSize = 14f
            isChecked = Prefs.get(c, key, def)
            setOnCheckedChangeListener { _, on -> Prefs.set(c, key, on) }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(c, 6) })
    }

    fun slider(c: Context, box: LinearLayout, title: String, key: String, lo: Int, hi: Int, def: Int, unit: String) {
        val lab = label(c, "$title: ${Prefs.getInt(c, key, def)}$unit")
        val bar = SeekBar(c).apply {
            max = hi - lo
            progress = Prefs.getInt(c, key, def) - lo
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + lo
                    Prefs.setInt(c, key, v)
                    lab.text = "$title: $v$unit"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        box.addView(lab)
        box.addView(bar)
    }

    fun colorRow(c: Context, box: LinearLayout, title: String, key: String) {
        box.addView(label(c, title))
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(c, 4), 0, dp(c, 4)) }
        COLORS.forEachIndexed { i, col ->
            row.addView(View(c).apply {
                background = GradientDrawable().apply {
                    setColor(col); cornerRadius = dp(c, 6).toFloat(); setStroke(dp(c, 2), Color.argb(140, 255, 255, 255))
                }
                setOnClickListener { Prefs.setInt(c, key, i) }
            }, LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)).apply { rightMargin = dp(c, 8) })
        }
        box.addView(row)
    }

    fun button(c: Context, box: LinearLayout, text: String, fill: Int = Color.rgb(50, 50, 58), onClick: (TextView) -> Unit): TextView {
        val b = TextView(c).apply {
            this.text = text; setTextColor(Color.WHITE); textSize = 14f
            setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
            background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(c, 8).toFloat() }
        }
        b.setOnClickListener { onClick(b) }
        box.addView(b, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(c, 8) })
        return b
    }

    fun cycle(c: Context, box: LinearLayout, title: String, key: String, options: List<String>) {
        fun text() = "$title: ${options[Prefs.getInt(c, key, 0).coerceIn(0, options.size - 1)]}  ▸"
        button(c, box, text()) { b ->
            Prefs.setInt(c, key, (Prefs.getInt(c, key, 0) + 1) % options.size)
            b.text = text()
        }
    }

    // forApp = true: tela principal do app (inclui o otimizador do Minecraft). false: painel dentro do jogo.
    fun build(c: Context, box: LinearLayout, forApp: Boolean, onReset: () -> Unit) {
        box.addView(heading(c, "MÓDULOS"))
        for ((title, key, def) in MODULES) toggle(c, box, title, key, def)

        box.addView(heading(c, "ALERTAS"))
        slider(c, box, "Alerta de calor a partir de", "heatlimit", 35, 50, 42, "°C")
        slider(c, box, "Alerta de bateria abaixo de", "batlimit", 5, 50, 20, "%")
        slider(c, box, "Lembrete de pausa a cada", "remindmin", 10, 120, 45, " min")

        box.addView(heading(c, "APARÊNCIA DO HUD"))
        slider(c, box, "Tamanho do texto", "txtsize", 8, 26, 14, "")
        slider(c, box, "Opacidade do fundo", "bgalpha", 0, 100, 35, "%")
        colorRow(c, box, "Cor do texto", "txtcolor")
        cycle(c, box, "Posição", "corner", CORNERS)
        toggle(c, box, "Texto em negrito", "bold", false)
        toggle(c, box, "Sombra no texto", "shadow", true)
        toggle(c, box, "Modo compacto (tudo em uma linha)", "compact", false)
        cycle(c, box, "Formato do relógio", "clockfmt", CLOCK_FORMATS)
        toggle(c, box, "Mostrar segundos no relógio", "seconds", true)

        box.addView(heading(c, "MIRA"))
        cycle(c, box, "Estilo", "crossstyle", CROSS_STYLES)
        slider(c, box, "Tamanho da mira", "crosssize", 20, 80, 40, "")
        slider(c, box, "Espessura da mira", "crossthick", 2, 10, 4, "")
        colorRow(c, box, "Cor da mira", "crosscolor")

        box.addView(heading(c, "BOTÃO \"W\" (menu no jogo)"))
        slider(c, box, "Tamanho do botão", "btnsize", 32, 64, 44, "")
        slider(c, box, "Opacidade do botão", "btnalpha", 20, 100, 80, "%")
        cycle(c, box, "Lado da tela", "btnside", SIDES)

        if (forApp) {
            box.addView(heading(c, "OTIMIZAÇÃO DO MINECRAFT (FPS)"))
            box.addView(note(c, "Muda as configurações de vídeo do próprio jogo para ganhar FPS. " +
                "Aplique ANTES de abrir o Minecraft (ele precisa estar fechado). Só funciona no Android 10 ou mais antigo, " +
                "e um backup das suas configurações é guardado para você restaurar."))
            slider(c, box, "Distância de renderização", "opt_viewdist", 4, 16, 8, " chunks")
            toggle(c, box, "Desligar gráficos bonitos", "opt_fancy", true)
            toggle(c, box, "Desligar céus bonitos", "opt_sky", true)
            toggle(c, box, "Folhas simples (sem transparência)", "opt_leaves", true)
            toggle(c, box, "Desligar iluminação suave", "opt_light", true)
            toggle(c, box, "Aplicar sozinho ao tocar em JOGAR", "opt_auto", false)
            button(c, box, "Aplicar otimização agora", Color.rgb(40, 120, 70)) { c.toast(McOptimizer.apply(c)) }
            button(c, box, "Restaurar configurações originais do jogo") { c.toast(McOptimizer.restore(c)) }
        }

        button(c, box, "Restaurar padrões do Wack Client", Color.rgb(120, 50, 50)) {
            Prefs.clear(c)
            c.toast("Padrões restaurados")
            onReset()
        }
    }
}

// ---------------------------------------------------------------- tela principal

class MainActivity : Activity() {
    private val red = Color.rgb(255, 80, 80)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bg = Color.rgb(18, 18, 22)
        window.statusBarColor = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(24), dp(24), dp(24), dp(32))
        }
        root.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo); adjustViewBounds = true
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(TextView(this).apply {
            text = "Minecraft Bedrock • Android"; setTextColor(Color.GRAY); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        val playBtn = Button(this).apply {
            text = "▶  JOGAR"; textSize = 20f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { setColor(red); cornerRadius = dp(12).toFloat() }
            setOnClickListener { startGame() }
        }
        root.addView(playBtn, LinearLayout.LayoutParams(MATCH, dp(64)).apply { topMargin = dp(24) })

        val stopBtn = Button(this).apply {
            text = "Parar HUD"; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(Color.rgb(50, 50, 58)); cornerRadius = dp(12).toFloat() }
            setOnClickListener { stopService(Intent(this@MainActivity, OverlayService::class.java)); toast("HUD parado") }
        }
        root.addView(stopBtn, LinearLayout.LayoutParams(MATCH, dp(48)).apply { topMargin = dp(12) })

        root.addView(SettingsUi.note(this, "Dentro do jogo, toque no botão vermelho \"W\" para abrir este mesmo menu " +
            "(sem a parte de otimização do Minecraft)."))

        SettingsUi.build(this, root, true) { recreate() }

        root.addView(SettingsUi.note(this, "\nO Wack Client no Android mostra um HUD por cima do jogo, sem modificar o Minecraft. " +
            "Ele não consegue ler o FPS do jogo (o Android não permite): para o FPS real use o pack de FPS dentro do Minecraft. " +
            "O CPS é experimental: só conta toques que começam sem outro dedo na tela. " +
            "O ping é a latência da sua internet, não a do servidor do jogo."))

        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(root) })
    }

    private fun startGame() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Ative \"Sobrepor a outros apps\" para o Wack Client e toque em JOGAR de novo")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        if (Prefs.get(this, "opt_auto", false)) toast(McOptimizer.apply(this))

        startForegroundService(Intent(this, OverlayService::class.java))

        val mc = packageManager.getLaunchIntentForPackage(MC_PACKAGE)
        if (mc == null) toast("Minecraft Bedrock não encontrado neste celular") else startActivity(mc)
    }
}

// ---------------------------------------------------------------- views do overlay

class CrosshairView(c: Context) : View(c) {
    var style = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    var color = Color.WHITE
        set(v) { if (field != v) { field = v; invalidate() } }
    var thickness = 4f
        set(v) { if (field != v) { field = v; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = width / 2f - thickness - 4f
        for (pass in 0..1) {
            val outline = pass == 0
            p.color = if (outline) Color.BLACK else color
            p.strokeWidth = if (outline) thickness + 4f else thickness
            when (style) {
                1 -> { p.style = Paint.Style.FILL; canvas.drawCircle(cx, cy, if (outline) thickness + 3f else thickness + 1f, p) }
                2 -> { p.style = Paint.Style.STROKE; canvas.drawCircle(cx, cy, r, p) }
                else -> {
                    p.style = Paint.Style.STROKE
                    canvas.drawLine(cx - r, cy, cx + r, cy, p)
                    canvas.drawLine(cx, cy - r, cx, cy + r, p)
                }
            }
        }
    }
}

// Janela de 1x1 pixel que recebe ACTION_OUTSIDE a cada toque fora dela (usado para contar CPS).
class TouchCounterView(c: Context, private val onTap: () -> Unit) : View(c) {
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_OUTSIDE) onTap()
        return false
    }
}

// ---------------------------------------------------------------- serviço do HUD

class HudLine(val text: String, val alert: Boolean = false)

class OverlayService : Service() {
    companion object { const val ACTION_STOP = "com.wack.client.STOP" }

    private lateinit var wm: WindowManager
    private var hud: TextView? = null
    private var cross: CrosshairView? = null
    private var touchView: TouchCounterView? = null
    private var menuBtn: TextView? = null
    private var panel: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private val taps = ArrayDeque<Long>()
    private var startTime = 0L
    private var lastBg = -1
    private var lastShadow: Boolean? = null
    private var fmtPattern = ""
    private var fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
    @Volatile private var pingMs = -1
    @Volatile private var pingRunning = false

    private val tick = object : Runnable {
        override fun run() { update(); handler.postDelayed(this, 250) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        goForeground()
        if (hud == null) setupViews()
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val channel = "wack"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, "Wack Client", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Wack Client ativo")
            .setContentText("Toque aqui para parar o HUD")
            .setContentIntent(stop)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun hudParams(w: Int, h: Int, gravity: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, HUD_FLAGS, PixelFormat.TRANSLUCENT
    ).apply { this.gravity = gravity }

    private fun touchableParams(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun sideGravity() =
        if (Prefs.getInt(this, "btnside", 0) == 1) Gravity.TOP or Gravity.END else Gravity.TOP or Gravity.START

    private fun setupViews() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try {
            val t = TextView(this).apply {
                setTextColor(Color.WHITE); textSize = 14f
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }
            wm.addView(t, hudParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { x = dp(12); y = dp(12) })
            hud = t

            val c = CrosshairView(this)
            wm.addView(c, hudParams(dp(40), dp(40), Gravity.CENTER))
            cross = c

            val tv = TouchCounterView(this) { taps.addLast(SystemClock.elapsedRealtime()) }
            wm.addView(tv, WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START })
            touchView = tv

            // Botão flutuante "W": abre o menu de módulos e ajustes sem sair do jogo.
            val btn = TextView(this).apply {
                text = "W"; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(255, 80, 80)) }
                setOnClickListener { togglePanel() }
            }
            val size = dp(Prefs.getInt(this, "btnsize", 44))
            wm.addView(btn, touchableParams(size, size).apply { gravity = sideGravity(); x = dp(12); y = dp(120) })
            menuBtn = btn
        } catch (e: Exception) {
            Toast.makeText(this, "Sem permissão para sobrepor apps", Toast.LENGTH_LONG).show()
            stopSelf(); return
        }
        startTime = SystemClock.elapsedRealtime()
        startPing()
        handler.post(tick)
    }

    // Mede a latência da internet (conexão TCP rápida a um servidor público), a cada 3 segundos.
    private fun startPing() {
        pingRunning = true
        Thread {
            while (pingRunning) {
                if (Prefs.get(this, "ping", false)) {
                    val t0 = SystemClock.elapsedRealtime()
                    pingMs = try {
                        java.net.Socket().use { it.connect(java.net.InetSocketAddress("1.1.1.1", 443), 1500) }
                        (SystemClock.elapsedRealtime() - t0).toInt()
                    } catch (_: Exception) { -1 }
                }
                try { Thread.sleep(3000) } catch (_: InterruptedException) { }
            }
        }.start()
    }

    private fun togglePanel() {
        panel?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
            panel = null
            return
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(14))
        }
        box.addView(TextView(this).apply {
            text = "WACK CLIENT"; setTextColor(Color.WHITE); textSize = 16f; typeface = Typeface.DEFAULT_BOLD
        })
        SettingsUi.build(this, box, false) { handler.post { togglePanel(); togglePanel() } }
        box.addView(TextView(this).apply {
            text = "Desligar o Wack Client"; setTextColor(Color.rgb(255, 120, 120)); textSize = 14f
            setPadding(0, dp(18), 0, dp(4))
            setOnClickListener { stopSelf() }
        })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.argb(240, 24, 24, 30))
            addView(box)
        }
        try {
            wm.addView(scroll, touchableParams(dp(300), (resources.displayMetrics.heightPixels * 0.85).toInt())
                .apply { gravity = sideGravity(); x = dp(64); y = dp(10) })
            panel = scroll
        } catch (_: Exception) {}
    }

    // ---------- atualização do HUD ----------

    private fun applySettings() {
        hud?.let { h ->
            h.textSize = Prefs.getInt(this, "txtsize", 14).toFloat()
            h.setTextColor(COLORS[Prefs.getInt(this, "txtcolor", 0).coerceIn(0, COLORS.size - 1)])
            h.typeface = if (Prefs.get(this, "bold", false)) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val shadow = Prefs.get(this, "shadow", true)
            if (lastShadow != shadow) { h.setShadowLayer(if (shadow) 3f else 0f, 1f, 1f, Color.BLACK); lastShadow = shadow }
            val bg = Color.argb(Prefs.getInt(this, "bgalpha", 35) * 255 / 100, 0, 0, 0)
            if (bg != lastBg) { h.setBackgroundColor(bg); lastBg = bg }

            val lp = h.layoutParams as WindowManager.LayoutParams
            var changed = false
            val g = when (Prefs.getInt(this, "corner", 0)) {
                1 -> Gravity.TOP or Gravity.END
                2 -> Gravity.BOTTOM or Gravity.START
                3 -> Gravity.BOTTOM or Gravity.END
                else -> Gravity.TOP or Gravity.START
            }
            if (lp.gravity != g) { lp.gravity = g; changed = true }
            val flags = HUD_FLAGS or (if (Prefs.get(this, "keepon", false)) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0)
            if (lp.flags != flags) { lp.flags = flags; changed = true }
            if (changed) try { wm.updateViewLayout(h, lp) } catch (_: Exception) {}
        }
        cross?.let { c ->
            c.style = Prefs.getInt(this, "crossstyle", 0)
            c.color = COLORS[Prefs.getInt(this, "crosscolor", 0).coerceIn(0, COLORS.size - 1)]
            c.thickness = Prefs.getInt(this, "crossthick", 4).toFloat()
            val size = dp(Prefs.getInt(this, "crosssize", 40))
            val clp = c.layoutParams as WindowManager.LayoutParams
            if (clp.width != size) {
                clp.width = size; clp.height = size
                try { wm.updateViewLayout(c, clp) } catch (_: Exception) {}
            }
        }
        menuBtn?.let { b ->
            val size = dp(Prefs.getInt(this, "btnsize", 44))
            val blp = b.layoutParams as WindowManager.LayoutParams
            var changed = false
            if (blp.width != size) { blp.width = size; blp.height = size; changed = true }
            val g = sideGravity()
            if (blp.gravity != g) { blp.gravity = g; changed = true }
            b.alpha = Prefs.getInt(this, "btnalpha", 80) / 100f
            if (changed) try { wm.updateViewLayout(b, blp) } catch (_: Exception) {}
        }
    }

    private fun clockText(): String {
        val h12 = Prefs.getInt(this, "clockfmt", 0) == 1
        val sec = Prefs.get(this, "seconds", true)
        val pattern = (if (h12) "hh:mm" else "HH:mm") + (if (sec) ":ss" else "") + (if (h12) " a" else "")
        if (pattern != fmtPattern) { fmt = SimpleDateFormat(pattern, Locale.getDefault()); fmtPattern = pattern }
        return fmt.format(Date())
    }

    @Suppress("DEPRECATION")
    private fun wifiText(): String {
        return try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wifi.connectionInfo
            if (info == null || info.networkId == -1) "Wi-Fi: desconectado"
            else {
                val q = when {
                    info.rssi >= -60 -> "ótimo"
                    info.rssi >= -70 -> "bom"
                    info.rssi >= -80 -> "fraco"
                    else -> "ruim"
                }
                "Wi-Fi: $q (${info.rssi} dBm)"
            }
        } catch (_: Exception) { "Wi-Fi: indisponível" }
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        while (taps.isNotEmpty() && now - taps.first() > 1000) taps.removeFirst()
        applySettings()

        val lines = ArrayList<HudLine>()
        if (Prefs.get(this, "cps", true)) lines.add(HudLine("CPS: ${taps.size}"))
        if (Prefs.get(this, "clock", true)) lines.add(HudLine(clockText()))
        if (Prefs.get(this, "date", false)) lines.add(HudLine(dateFmt.format(Date())))

        val playedMs = now - startTime
        if (Prefs.get(this, "playtime", false)) {
            val sec = playedMs / 1000
            lines.add(HudLine("Jogando: %d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60)))
        }

        val bat = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val status = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempC = (bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1) / 10.0

        if (Prefs.get(this, "battery", true) && pct >= 0) lines.add(HudLine("Bateria: $pct%" + if (charging) " ⚡" else ""))
        if (Prefs.get(this, "batttemp", false) && tempC >= 0) lines.add(HudLine("Temp: %.1f°C".format(tempC)))

        if (Prefs.get(this, "ram", false)) {
            val mi = ActivityManager.MemoryInfo()
            (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            lines.add(HudLine("RAM livre: ${mi.availMem / 1048576} MB"))
        }
        if (Prefs.get(this, "storage", false)) {
            try {
                val st = StatFs(Environment.getDataDirectory().path)
                lines.add(HudLine("Espaço livre: %.1f GB".format(st.availableBytes / 1073741824.0)))
            } catch (_: Exception) {}
        }
        if (Prefs.get(this, "ping", false)) lines.add(HudLine(if (pingMs >= 0) "Ping: $pingMs ms" else "Ping: --"))
        if (Prefs.get(this, "wifi", false)) lines.add(HudLine(wifiText()))

        // alertas (aparecem em vermelho)
        if (Prefs.get(this, "heatalert", true) && tempC >= Prefs.getInt(this, "heatlimit", 42))
            lines.add(HudLine("⚠ CALOR: %.0f°C".format(tempC), true))
        if (Prefs.get(this, "lowbat", true) && pct in 0 until Prefs.getInt(this, "batlimit", 20) && !charging)
            lines.add(HudLine("⚠ Bateria baixa: $pct%", true))
        if (Prefs.get(this, "reminder", false)) {
            val interval = Prefs.getInt(this, "remindmin", 45) * 60_000L
            if (playedMs >= interval && playedMs % interval < 20_000L) lines.add(HudLine("⚠ Faça uma pausa!", true))
        }

        val sep = if (Prefs.get(this, "compact", false)) "  |  " else "\n"
        val sb = SpannableStringBuilder()
        lines.forEachIndexed { i, l ->
            if (i > 0) sb.append(sep)
            val start = sb.length
            sb.append(l.text)
            if (l.alert) sb.setSpan(ForegroundColorSpan(Color.rgb(255, 90, 90)), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        hud?.apply {
            text = sb
            visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
        }
        cross?.visibility = if (Prefs.get(this, "cross", false)) View.VISIBLE else View.GONE
    }

    override fun onDestroy() {
        pingRunning = false
        handler.removeCallbacks(tick)
        try { hud?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { cross?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { touchView?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { menuBtn?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { panel?.let { wm.removeView(it) } } catch (_: Exception) {}
        hud = null; cross = null; touchView = null; menuBtn = null; panel = null
        super.onDestroy()
    }
}
