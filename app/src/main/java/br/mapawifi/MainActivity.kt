package br.mapawifi

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.Handler
import android.os.HandlerThread
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Session
import com.google.ar.core.Config
import com.google.ar.core.TrackingState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.PermissionRequest
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

/** Protótipo de trajeto automático por GPS; não utiliza sensores inerciais. */
class MainActivity : Activity() {
    private var retorno: ValueCallback<Array<Uri>>? = null
    private var daCamera: Uri? = null
    private var webView: WebView? = null
    private var locationManager: LocationManager? = null
    private var tracking = false
    private var sensorManager: SensorManager? = null
    private var motionListener: SensorEventListener? = null
    private var arSession: Session? = null
    private var arThread: HandlerThread? = null
    private var arHandler: Handler? = null
    private var arInstallRequested = false
    private var arLoop: Runnable? = null
    private var motionHandler: Handler? = null
    private var motionCheck: Runnable? = null
    private var pendingCamera: PermissionRequest? = null
    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val bearing = if (location.hasBearing()) location.bearing else -1f
            val speed = if (location.hasSpeed()) location.speed else 0f
            val speedAccuracy = if (Build.VERSION.SDK_INT >= 26 && location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond else -1f
            val bearingAccuracy = if (Build.VERSION.SDK_INT >= 26 && location.hasBearingAccuracy()) location.bearingAccuracyDegrees else -1f
            val elapsed = location.elapsedRealtimeNanos
            val mock = if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider
            val js = "window.onGpsFix && window.onGpsFix(${location.latitude},${location.longitude},${location.accuracy},$speed,$bearing,${location.hasBearing()},$speedAccuracy,$bearingAccuracy,$elapsed,$mock,'${location.provider ?: ""}');"
            runOnUiThread { webView?.evaluateJavascript(js, null) }
        }
        @Deprecated("Deprecated in Android") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) { runOnUiThread { webView?.evaluateJavascript("window.onGpsStatus && window.onGpsStatus('GPS indisponível')", null) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val web = WebView(this)
        webView = web
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.addJavascriptInterface(Ponte(), "AndroidWifi")
        web.fitsSystemWindows = true
        web.setBackgroundColor(0xFF0C0B0D.toInt())
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    if (!request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) { request.deny(); return@runOnUiThread }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    } else {
                        pendingCamera?.deny()
                        pendingCamera = request
                        requestPermissions(arrayOf(Manifest.permission.CAMERA), 3)
                    }
                }
            }
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>,
                                           params: FileChooserParams): Boolean {
                retorno?.onReceiveValue(null)
                retorno = callback
                escolherFoto()
                return true
            }
        }
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // O Android exige a permissão de localização para informar o nome da rede e listar redes próximas.
        // O app não usa o GPS para posicionar nada.
        requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACTIVITY_RECOGNITION), 1)
    }

    override fun onResume() { super.onResume(); webView?.onResume(); notifyJs("window.onAppResume && window.onAppResume()") }
    override fun onPause() { notifyJs("window.onAppPause && window.onAppPause()"); stopGps(); stopMotionSensors(); stopArCore(); webView?.onPause(); super.onPause() }
    override fun onDestroy() { stopGps(); stopArCore(); super.onDestroy() }

    /** A câmera é pedida só quando o mapa é aberto; a resposta libera ou nega o vídeo no WebView. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 3) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            val req = pendingCamera
            pendingCamera = null
            if (ok) req?.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else req?.deny()
        }
    }

    /** Inicia rastreamento espacial opcional. O app continua funcional sem ARCore. */
    private fun startArCore() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notifyJs("window.onArStatus && window.onArStatus(false,'Permita o uso da câmera para rastreamento visual.')")
            return
        }
        try {
            val install = ArCoreApk.getInstance().requestInstall(this, !arInstallRequested)
            if (install == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                arInstallRequested = true
                notifyJs("window.onArStatus && window.onArStatus(false,'Conclua a instalação do Google Play Services para RA e toque em iniciar novamente.')")
                return
            }
            stopArCore()
            val session = Session(this)
            val config = Config(session)
            config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            session.configure(config)
            session.resume()
            arSession = session
            val thread = HandlerThread("MapaWifi-ARCore").apply { start() }
            arThread = thread
            val handler = Handler(thread.looper)
            arHandler = handler
            val loop = object : Runnable {
                override fun run() {
                    val active = arSession ?: return
                    try {
                        val frame = active.update()
                        val camera = frame.camera
                        val pose = camera.pose
                        val state = camera.trackingState
                        if (state == TrackingState.TRACKING) {
                            val t = pose.translation
                            val js = "window.onArPose && window.onArPose(${t[0]},${t[1]},${t[2]},true)"
                            runOnUiThread { webView?.evaluateJavascript(js, null) }
                        } else {
                            runOnUiThread { webView?.evaluateJavascript("window.onArPose && window.onArPose(0,0,0,false)", null) }
                        }
                    } catch (_: Exception) { }
                    if (arSession != null) handler.postDelayed(this, 50L)
                }
            }
            arLoop = loop
            handler.post(loop)
            notifyJs("window.onArStatus && window.onArStatus(true,'Rastreamento visual ARCore ativo. Caminhe devagar e mantenha a câmera apontada para o ambiente.')")
        } catch (e: Exception) {
            stopArCore()
            val reason = (e.message ?: "ARCore indisponível").replace("\\", "\\\\").replace("'", "\\'")
            notifyJs("window.onArStatus && window.onArStatus(false,'ARCore indisponível: $reason')")
        }
    }


    /** Direção: bússola + giroscópio (ou bússola + acelerômetro). Passos: detector, contador ou acelerômetro. */
    private fun startMotionSensors(): String {
        val manager = sensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as SensorManager)
        sensorManager = manager
        val rotation = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val game = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val step = manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val counter = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magnetic = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val recognitionGranted = Build.VERSION.SDK_INT < 29 || checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        stopMotionSensors()
        val magAccel = rotation == null && game == null && accel != null && magnetic != null
        val absolute = rotation != null || magAccel
        var lastCount = -1f
        val listener = object : SensorEventListener {
            var useAccel = false
            var autoAccel = false
            var detectorSteps = 0
            private val matrix = FloatArray(9)
            private val gravity = FloatArray(3)
            private val geo = FloatArray(3)
            private var haveGravity = false
            private var haveGeo = false
            private var rotDeg: Float? = null
            private var gameDeg: Float? = null
            private var offset: Float? = null
            private var lastSent = 0L
            private var grav = 9.81f
            private var smooth = 0f
            private var prev = 0f
            private var prev2 = 0f
            private var lastStepMs = 0L

            private fun wrap(a: Float): Float { var d = a % 360f; if (d > 180f) d -= 360f; if (d <= -180f) d += 360f; return d }
            private fun norm(a: Float): Float { var d = a % 360f; if (d < 0f) d += 360f; return d }

            /** Direção para onde o celular aponta, deitado (topo) ou em pé (câmera traseira). */
            private fun azimuthMatrix(m: FloatArray): Float {
                val flat = Math.abs(m[8]) > 0.7f
                val east = if (flat) m[1] else -m[2]
                val north = if (flat) m[4] else -m[5]
                return Math.toDegrees(Math.atan2(east.toDouble(), north.toDouble())).toFloat()
            }
            private fun azimuth(values: FloatArray): Float {
                SensorManager.getRotationMatrixFromVector(matrix, values)
                return azimuthMatrix(matrix)
            }

            /** O giroscópio dá direção estável; a bússola corrige a deriva aos poucos. */
            private fun updateOffset() {
                val r = rotDeg ?: return
                val g = gameDeg ?: return
                val d = wrap(r - g)
                val o = offset
                offset = if (o == null) d else wrap(o + 0.01f * wrap(d - o))
            }

            private fun emitHeading() {
                val now = SystemClock.elapsedRealtime()
                if (now - lastSent < 80) return
                val g = gameDeg
                val o = offset
                val h = (if (g != null && o != null) norm(g + o) else (rotDeg ?: g)) ?: return
                lastSent = now
                notifyJs("window.onMotionSensor && window.onMotionSensor(${Math.toRadians(h.toDouble())},0,true,$absolute)")
            }

            private fun lowPass(target: FloatArray, values: FloatArray, first: Boolean) {
                for (i in 0 until 3) target[i] = if (first) values[i] else 0.8f * target[i] + 0.2f * values[i]
            }

            private fun accelStep(event: SensorEvent) {
                val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
                val m = Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
                grav = 0.98f * grav + 0.02f * m
                smooth = 0.6f * smooth + 0.4f * (m - grav)
                val t = event.timestamp / 1_000_000L
                if (prev > prev2 && prev >= smooth && prev > 1.4f && t - lastStepMs > 320) {
                    lastStepMs = t
                    notifyJs("window.onMotionSensor && window.onMotionSensor(null,1,false,false)")
                }
                prev2 = prev; prev = smooth
            }

            /** Quando o sensor de passos do aparelho funciona, o acelerômetro de reserva é desligado. */
            private fun hardwareStep() {
                detectorSteps++
                if (autoAccel && useAccel) {
                    useAccel = false
                    autoAccel = false
                    if (!magAccel && accel != null) manager.unregisterListener(this, accel)
                }
            }

            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> { rotDeg = azimuth(event.values); updateOffset(); emitHeading() }
                    Sensor.TYPE_GAME_ROTATION_VECTOR -> { gameDeg = azimuth(event.values); updateOffset(); emitHeading() }
                    Sensor.TYPE_STEP_DETECTOR -> { hardwareStep(); notifyJs("window.onMotionSensor && window.onMotionSensor(null,1,false,false)") }
                    Sensor.TYPE_STEP_COUNTER -> {
                        val count = event.values[0]
                        if (lastCount >= 0f && count > lastCount) {
                            hardwareStep()
                            repeat((count - lastCount).toInt().coerceAtMost(5)) { notifyJs("window.onMotionSensor && window.onMotionSensor(null,1,false,false)") }
                        }
                        lastCount = count
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        if (magAccel) { lowPass(gravity, event.values, !haveGravity); haveGravity = true }
                        if (useAccel) accelStep(event)
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> if (magAccel) {
                        lowPass(geo, event.values, !haveGeo); haveGeo = true
                        if (haveGravity) {
                            val r = FloatArray(9)
                            if (SensorManager.getRotationMatrix(r, null, gravity, geo)) { rotDeg = azimuthMatrix(r); emitHeading() }
                        }
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        var headingReady = false
        if (rotation != null && manager.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_GAME)) headingReady = true
        if (game != null && manager.registerListener(listener, game, SensorManager.SENSOR_DELAY_GAME)) headingReady = true
        if (magAccel) {
            val a = manager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)
            val m = manager.registerListener(listener, magnetic, SensorManager.SENSOR_DELAY_GAME)
            if (a && m) headingReady = true
        }
        var stepSource = "nenhum"
        if (recognitionGranted && step != null && manager.registerListener(listener, step, SensorManager.SENSOR_DELAY_NORMAL)) stepSource = "detector de passos"
        else if (recognitionGranted && counter != null && manager.registerListener(listener, counter, SensorManager.SENSOR_DELAY_NORMAL)) stepSource = "contador de passos"
        else if (accel != null && (magAccel || manager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME))) { listener.useAccel = true; stepSource = "acelerômetro" }
        val stepsReady = stepSource != "nenhum"
        if (headingReady || stepsReady) motionListener = listener
        // Alguns aparelhos têm o detector de passos mas ele não responde: liga o acelerômetro de reserva.
        if (stepSource != "acelerômetro" && accel != null && motionListener === listener) {
            val handler = Handler(Looper.getMainLooper())
            val check = object : Runnable {
                override fun run() {
                    if (motionListener !== listener) return
                    if (listener.detectorSteps == 0 && !listener.useAccel) {
                        if (magAccel || manager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)) { listener.useAccel = true; listener.autoAccel = true }
                    }
                    handler.postDelayed(this, 6000L)
                }
            }
            motionHandler = handler
            motionCheck = check
            handler.postDelayed(check, 6000L)
        }
        val headingInfo = if (!headingReady) "sem sensor de direção" else if (magAccel) "bússola" else if (absolute) "bússola + giroscópio" else "giroscópio"
        return "MOTION:heading=${headingReady.compareTo(false)};steps=${stepsReady.compareTo(false)}. Direção: $headingInfo. Passos: $stepSource."
    }

    private fun stopMotionSensors() {
        try { motionCheck?.let { motionHandler?.removeCallbacks(it) } } catch (_: Exception) { }
        motionCheck = null
        try { motionListener?.let { sensorManager?.unregisterListener(it) } } catch (_: Exception) { }
        motionListener = null
    }

    private fun notifyJs(script: String) { runOnUiThread { webView?.evaluateJavascript(script, null) } }

    private fun stopArCore() {
        try { arLoop?.let { arHandler?.removeCallbacks(it) } } catch (_: Exception) { }
        arLoop = null
        try { arSession?.pause() } catch (_: Exception) { }
        try { arSession?.close() } catch (_: Exception) { }
        arSession = null
        try { arThread?.quitSafely() } catch (_: Exception) { }
        arThread = null
        arHandler = null
    }

    /** GPS e localização por rede (Wi-Fi e antenas) juntos: o que estiver disponível alimenta o mapa. */
    private fun startGps(): String {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return "Permita o acesso à localização."
        return try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            locationManager = lm
            stopGps()
            val fontes = ArrayList<String>()
            if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener, Looper.getMainLooper())
                fontes.add("GPS")
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, gpsListener, Looper.getMainLooper())
                fontes.add("localização por rede")
            }
            if (fontes.isEmpty()) return "Ative a localização/GPS do celular."
            tracking = true
            "Rastreamento iniciado (" + fontes.joinToString(" + ") + ")."
        } catch (e: Exception) { "Não foi possível iniciar o GPS: ${e.message ?: "erro desconhecido"}" }
    }
    private fun stopGps() { try { if (tracking) locationManager?.removeUpdates(gpsListener) } catch (_: Exception) {}; tracking = false }

    /** Oferece a câmera do próprio Android (para fotografar a planta) e a galeria. */
    private fun escolherFoto() {
        val galeria = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        val escolha = Intent.createChooser(galeria, "Foto do local")
        daCamera = null
        if (Build.VERSION.SDK_INT >= 29) {
            val dados = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "mapa-wifi-${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            daCamera = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, dados)
            daCamera?.let {
                val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, it)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                escolha.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera))
            }
        }
        startActivityForResult(escolha, 2)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != 2) return
        val uri = if (resultCode != RESULT_OK) null else data?.data ?: daCamera
        if (uri != daCamera) daCamera?.let { contentResolver.delete(it, null, null) }
        retorno?.onReceiveValue(uri?.let { arrayOf(it) })
        retorno = null
    }

    inner class Ponte {
        @JavascriptInterface fun openSpeedTest() { runOnUiThread { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.minhaconexao.com.br/"))) } catch (_: Exception) { } } }
        @JavascriptInterface fun openAppSettings() { runOnUiThread { try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) { } } }
        @JavascriptInterface fun startTracking(): String = startGps()
        @JavascriptInterface fun startMotionTracking(): String = startMotionSensors()
        @JavascriptInterface fun stopMotionTracking(): String { stopMotionSensors(); return "Sensores encerrados." }
        @JavascriptInterface fun startArTracking() { runOnUiThread { startArCore() } }
        @JavascriptInterface fun stopArTracking() { runOnUiThread { stopArCore(); notifyJs("window.onArStatus && window.onArStatus(false,'Rastreamento visual encerrado.')") } }
        @JavascriptInterface fun stopTracking(): String { stopGps(); return "Rastreamento GPS encerrado." }
        /** Pede uma nova varredura de redes; o Android limita a frequência. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun scan(): String {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                return JSONObject().put("started", false).put("reason", "Permissão de localização precisa necessária para listar redes próximas.").toString()
            return try {
                val iniciou = wifi.startScan()
                JSONObject().put("started", iniciou)
                    .put("reason", if (iniciou) "Busca solicitada." else "Android limitou a nova busca; exibindo a última leitura disponível.")
                    .toString()
            } catch (e: Exception) {
                JSONObject().put("started", false).put("reason", e.message ?: "Falha ao iniciar a busca.").toString()
            }
        }

        /** Redes retornadas pelo Android. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun scanResults(): String {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lista = JSONArray()
            try {
                val agora = SystemClock.elapsedRealtimeNanos()
                for (r in wifi.scanResults ?: emptyList()) {
                    val idade = ((agora - r.timestamp * 1000L).coerceAtLeast(0L) / 1_000_000_000L)
                    lista.put(JSONObject()
                        .put("ssid", r.SSID?.takeIf { it.isNotBlank() } ?: "(rede oculta)")
                        .put("frequency", r.frequency)
                        .put("rssi", r.level)
                        .put("channelWidthMhz", when (r.channelWidth) {
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_20MHZ -> 20
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_160MHZ -> 160
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 8080
                            else -> 0
                        })
                        .put("centerFreq0", r.centerFreq0)
                        .put("centerFreq1", r.centerFreq1)
                        .put("ageSeconds", idade)
                        .put("capabilities", r.capabilities ?: ""))
                }
            } catch (_: SecurityException) { }
            return lista.toString()
        }

        /** Sinal real da rede Wi-Fi conectada, informado pelo Android. */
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
