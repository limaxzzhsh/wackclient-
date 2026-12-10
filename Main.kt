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
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val MC_PACKAGE = "com.mojang.minecraftpe"

// (nome na tela, chave salva, ligado por padrão)
val MODULES = listOf(
    Triple("CPS (cliques por segundo)", "cps", true),
    Triple("Relógio", "clock", true),
    Triple("Bateria", "battery", true),
    Triple("RAM livre", "ram", false),
    Triple("Mira (crosshair)", "cross", false),
)

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("wack", Context.MODE_PRIVATE)
    fun get(c: Context, key: String, def: Boolean) = sp(c).getBoolean(key, def)
    fun set(c: Context, key: String, v: Boolean) = sp(c).edit().putBoolean(key, v).apply()
}

class MainActivity : Activity() {
    private val red = Color.rgb(255, 80, 80)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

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
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(TextView(this).apply {
            text = "Minecraft Bedrock • Android"; setTextColor(Color.GRAY); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val playBtn = Button(this).apply {
            text = "▶  JOGAR"; textSize = 20f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { setColor(red); cornerRadius = dp(12).toFloat() }
            setOnClickListener { startGame() }
        }
        root.addView(playBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(24) })

        val stopBtn = Button(this).apply {
            text = "Parar HUD"; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(Color.rgb(50, 50, 58)); cornerRadius = dp(12).toFloat() }
            setOnClickListener { stopService(Intent(this@MainActivity, OverlayService::class.java)); toast("HUD parado") }
        }
        root.addView(stopBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(12) })

        root.addView(TextView(this).apply {
            text = "MÓDULOS"; setTextColor(Color.GRAY); textSize = 12f; typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(28) })

        for ((label, key, def) in MODULES) {
            root.addView(Switch(this).apply {
                text = label; setTextColor(Color.WHITE); textSize = 16f
                isChecked = Prefs.get(this@MainActivity, key, def)
                setOnCheckedChangeListener { _, on -> Prefs.set(this@MainActivity, key, on) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        }

        root.addView(TextView(this).apply {
            text = "OTIMIZAÇÃO (dentro do Minecraft)\n\n" +
                "• Vídeo → Distância de renderização: 6 a 8 chunks\n" +
                "• Desligue Gráficos bonitos, Céus bonitos e Iluminação suave (os nomes mudam por versão)\n" +
                "• Sua tela é de 60 Hz: ela nunca mostra mais que 60 FPS. Deixe o limite/VSync em 60\n" +
                "• Feche os outros apps antes de jogar e desligue a economia de bateria\n" +
                "• Evite deixar o celular esquentar (calor derruba o FPS)"
            setTextColor(Color.rgb(200, 200, 205)); textSize = 13f
            setBackgroundColor(Color.rgb(28, 28, 34)); setPadding(dp(14), dp(12), dp(14), dp(12))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(24) })

        root.addView(TextView(this).apply {
            text = "O Wack Client no Android mostra um HUD por cima do jogo, sem modificar o Minecraft. " +
                "O CPS é experimental: só conta toques que começam sem outro dedo na tela."
            setTextColor(Color.GRAY); textSize = 12f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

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

        startForegroundService(Intent(this, OverlayService::class.java))

        val mc = packageManager.getLaunchIntentForPackage(MC_PACKAGE)
        if (mc == null) toast("Minecraft Bedrock não encontrado neste celular") else startActivity(mc)
    }
}

class CrosshairView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = width / 2f - 6f
        p.color = Color.BLACK; p.strokeWidth = 8f
        canvas.drawLine(cx - r, cy, cx + r, cy, p); canvas.drawLine(cx, cy - r, cx, cy + r, p)
        p.color = Color.WHITE; p.strokeWidth = 4f
        canvas.drawLine(cx - r, cy, cx + r, cy, p); canvas.drawLine(cx, cy - r, cx, cy + r, p)
    }
}

// Janela de 1x1 pixel que recebe ACTION_OUTSIDE a cada toque fora dela (usado para contar CPS).
class TouchCounterView(c: Context, private val onTap: () -> Unit) : View(c) {
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_OUTSIDE) onTap()
        return false
    }
}

class OverlayService : Service() {
    companion object { const val ACTION_STOP = "com.wack.client.STOP" }

    private lateinit var wm: WindowManager
    private var hud: TextView? = null
    private var cross: CrosshairView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var touchView: TouchCounterView? = null
    private val taps = ArrayDeque<Long>()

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

    private fun params(w: Int, h: Int, gravity: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { this.gravity = gravity }

    private fun setupViews() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try {
            val t = TextView(this).apply {
                setTextColor(Color.WHITE); textSize = 14f
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
                setBackgroundColor(Color.argb(90, 0, 0, 0))
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }
            wm.addView(t, params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START).apply { x = dp(12); y = dp(12) })
            hud = t

            val c = CrosshairView(this)
            wm.addView(c, params(dp(40), dp(40), Gravity.CENTER))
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
        } catch (e: Exception) {
            Toast.makeText(this, "Sem permissão para sobrepor apps", Toast.LENGTH_LONG).show()
            stopSelf(); return
        }
        handler.post(tick)
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        while (taps.isNotEmpty() && now - taps.first() > 1000) taps.removeFirst()

        val lines = ArrayList<String>()
        if (Prefs.get(this, "cps", true)) lines.add("CPS: ${taps.size}")
        if (Prefs.get(this, "clock", true)) lines.add(timeFmt.format(Date()))
        if (Prefs.get(this, "battery", true)) {
            val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0) lines.add("Bateria: ${level * 100 / scale}%")
        }
        if (Prefs.get(this, "ram", false)) {
            val mi = ActivityManager.MemoryInfo()
            (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            lines.add("RAM livre: ${mi.availMem / 1048576} MB")
        }
        hud?.apply {
            text = lines.joinToString("\n")
            visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
        }
        cross?.visibility = if (Prefs.get(this, "cross", false)) View.VISIBLE else View.GONE
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        try { hud?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { cross?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { touchView?.let { wm.removeView(it) } } catch (_: Exception) {}
        hud = null; cross = null; touchView = null
        super.onDestroy()
    }
}
