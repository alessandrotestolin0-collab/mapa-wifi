package br.mapawifi

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

class MainActivity : Activity(), SensorEventListener {
    private lateinit var web: WebView
    private lateinit var sensors: SensorManager
    private var inicio: Float? = null
    private var rumo = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.addJavascriptInterface(Ponte(), "AndroidWifi")
        web.fitsSystemWindows = true
        web.setBackgroundColor(0xFF0B1220.toInt())
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
        val pedidos = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 29) pedidos.add(Manifest.permission.ACTIVITY_RECOGNITION)
        requestPermissions(pedidos.toTypedArray(), 1)
    }

    private fun direcao(): Sensor? =
        sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private fun permitido() = Build.VERSION.SDK_INT < 29 ||
        checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun ligar() {
        sensors.unregisterListener(this)
        val passo = sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) ?: return
        val giro = direcao() ?: return
        if (!permitido()) return
        sensors.registerListener(this, passo, SensorManager.SENSOR_DELAY_NORMAL)
        sensors.registerListener(this, giro, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onResume() { super.onResume(); ligar() }
    override fun onPause() { sensors.unregisterListener(this); super.onPause() }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
            web.evaluateJavascript("passo($rumo)", null)
            return
        }
        val m = FloatArray(9)
        val o = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(m, e.values)
        SensorManager.getOrientation(m, o)
        val graus = Math.toDegrees(o[0].toDouble()).toFloat()
        val base = inicio ?: graus.also { inicio = it }
        rumo = graus - base
    }

    inner class Ponte {
        /** Liga os sensores; devolve "" se deu certo ou o motivo da falha. */
        @JavascriptInterface
        fun sensores(): String {
            if (sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) == null || direcao() == null)
                return "Este celular não tem os sensores de passo e direção necessários."
            if (!permitido()) return "Permita \"Atividade física\" nas configurações do app."
            runOnUiThread { ligar() }
            return ""
        }

        @JavascriptInterface
        fun zerar() { runOnUiThread { inicio = null; rumo = 0f } }

        /** Sinal real da rede conectada; "null" se não houver Wi-Fi. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun read(): String {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wifi.connectionInfo ?: return "null"
            if (info.rssi <= -127 || info.rssi >= 0) return "null"
            val nome = info.ssid.trim('"').takeUnless { it == "<unknown ssid>" } ?: "Rede Wi-Fi"
            return JSONObject().put("rssi", info.rssi).put("ssid", nome)
                .put("freq", info.frequency).put("speed", info.linkSpeed).toString()
        }
    }
}
