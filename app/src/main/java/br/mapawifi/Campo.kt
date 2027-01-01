package br.mapawifi

import android.app.Activity
import android.content.*
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.*
import android.webkit.JavascriptInterface
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.File
import java.net.Inet4Address
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.json.JSONArray

class Campo(private val app: Activity, private val send: (String)->Unit) {
    private val dir = File(app.noBackupFilesDir,"visitas").apply { mkdirs() }
    private fun file(id:String):File {
        require(id.matches(Regex("[0-9]{10,18}")))
        return File(dir,"$id.json")
    }
    @JavascriptInterface fun saveVisit(raw:String):String = try {
        val data=JSONObject(raw)
        val id=data.getString("id")
        val target=file(id)
        require(!target.exists() && raw.length < 12000000)
        val temp=File(dir,"$id.tmp")
        temp.writeText(raw)
        check(temp.renameTo(target))
        id
    } catch (_:Exception) { "" }
    @JavascriptInterface fun visits():String {
        val list=JSONArray()
        dir.listFiles()?.filter { it.extension=="json" }?.sortedByDescending{it.name}?.forEach { f ->
            runCatching {
                val v=JSONObject(f.readText())
                val row=JSONObject()
                for(k in listOf("id","client","order","stage","avg","good","count","band"))row.put(k,v.opt(k))
                list.put(row)
            }
        }
        return list.toString()
    }
    @JavascriptInterface fun visit(id:String)=runCatching {file(id).readText()}.getOrDefault("null")
    @JavascriptInterface fun removeVisit(id:String)=runCatching {file(id).delete()}.getOrDefault(false)

    private val busy=java.util.concurrent.atomic.AtomicBoolean()
    private fun ping(iface:String,host:String):JSONObject {
        val out=JSONObject().put("host",host)
        if(host.isBlank() || !iface.matches(Regex("[A-Za-z0-9_.-]+")))return out
        return try {
            val pb=ProcessBuilder("/system/bin/ping","-n","-I",iface,"-c","6","-i","1","-W","1",host)
            pb.environment()["LC_ALL"]="C"
            val process=pb.redirectErrorStream(true).start()
            if(!process.waitFor(10,TimeUnit.SECONDS)){process.destroyForcibly();return out}
            val raw=process.inputStream.bufferedReader().readText()
            val values=Regex("time[=<]([0-9.]+)").findAll(raw).mapNotNull { it.groupValues[1].toDoubleOrNull() }.take(6).toList()
            if(!raw.contains("6 packets transmitted"))return out
            out.put("received",values.size).put("sent",6)
            if(values.isNotEmpty())out.put("ms",values.average())
            if(values.size>1)out.put("jitter",values.zipWithNext { a,b -> kotlin.math.abs(b-a) }.average())
            out
        }catch(_:Exception){out}
    }
    @JavascriptInterface fun latency():Boolean {
        if(!busy.compareAndSet(false,true))return false
        kotlin.concurrent.thread {
            val result=JSONObject()
            try {
                val cm=app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val net=cm.activeNetwork ?: error("wifi")
                check(cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true)
                val props=cm.getLinkProperties(net) ?: error("wifi")
                val iface=props.interfaceName ?: error("wifi")
                val gateway=props.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress ?: ""
                val local=java.util.concurrent.FutureTask<JSONObject>{ping(iface,gateway)}
                Thread(local).start()
                val external=ping(iface,"1.1.1.1")
                val router=local.get()
                check(cm.activeNetwork==net)
                result.put("router",router).put("internet",external)
            } catch(_:Exception){result.put("error","Conecte o aparelho ao Wi-Fi como rede principal e repita.")}
            finally{busy.set(false);send("window.resultadoPing && window.resultadoPing($result)")}
        }
        return true
    }
    @JavascriptInterface fun sharePdf(id:String) {
        kotlin.concurrent.thread {
            try {
                val v=JSONObject(file(id).readText())
                val folder=File(app.cacheDir,"laudos").apply{mkdirs()}
                folder.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>86400000}?.forEach{it.delete()}
                val pdf=File(folder,"SIM-Mapa-$id.pdf")
                val doc=PdfDocument()
                val paint=Paint(Paint.ANTI_ALIAS_FLAG)
                val page=doc.startPage(PdfDocument.PageInfo.Builder(595,842,1).create())
                val c=page.canvas
                fun label(s:String,y:Int,size:Float=12f,bold:Boolean=false){
                    paint.textSize=size;paint.isFakeBoldText=bold;paint.color=Color.rgb(30,26,32)
                    val value=s.replace('\n',' ')
                    val count=paint.breakText(value,true,510f,null)
                    c.drawText(value.take(count)+(if(count<value.length)"…" else ""),36f,y.toFloat(),paint)
                }
                paint.color=Color.rgb(255,106,0);c.drawRect(36f,26f,559f,31f,paint)
                label("SIM Digital   |   Cobertura Wi-Fi",65,22f,true)
                label(v.optString("date")+"   •   "+v.optString("stage")+"   •   "+v.optString("band"),87)
                label("Cliente: "+v.optString("client"),111,14f,true)
                label("OS: "+v.optString("order")+"   •   Técnico: "+v.optString("tech"),130)
                label("Plano: "+v.optString("plan")+"   •   Equipamento: "+v.optString("device"),148)
                label("Rede: "+v.optString("ssid"),167)
                label(v.optString("metrics"),193,13f,true)
                val bytes=Base64.decode(v.getString("map").substringAfter(","),Base64.DEFAULT)
                val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: error("map")
                val rect=RectF(36f,207f,559f,535f)
                val scale=minOf(rect.width()/bitmap.width,rect.height()/bitmap.height)
                val w=bitmap.width*scale/2f
                val h=bitmap.height*scale/2f
                c.drawBitmap(bitmap,null,RectF(rect.centerX()-w,rect.centerY()-h,rect.centerX()+w,rect.centerY()+h),null)
                bitmap.recycle()
                label("RSSI (dBm)    Excelente ≥ -57    Bom ≥ -64    Limite ≥ -71    Ruim ≥ -80    Muito ruim < -80",553,10f)
                val lines=v.getJSONArray("lines")
                for(i in 0 until minOf(lines.length(),11))label(lines.optString(i),580+19*i,11f,i==0)
                label("Percurso estimado. O percentual considera os pontos medidos, não a área total do imóvel.",806,10f)
                doc.finishPage(page)
                val photos=v.optJSONArray("photos") ?: JSONArray().apply {
                    v.optString("photo").takeIf{it.isNotBlank()}?.let{put(it)}
                }
                val total=minOf(3,photos.length())
                for(i in 0 until total){
                    val photo=photos.getString(i)
                    val extra=doc.startPage(PdfDocument.PageInfo.Builder(595,842,i+2).create())
                    val bytesPhoto=Base64.decode(photo.substringAfter(","),Base64.DEFAULT)
                    val img=BitmapFactory.decodeByteArray(bytesPhoto,0,bytesPhoto.size) ?: error("photo")
                    paint.textSize=18f;paint.isFakeBoldText=true
                    extra.canvas.drawText("SIM Digital   |   Foto da instalação  ${i+1}/$total",36f,58f,paint)
                    val k=minOf(520f/img.width,700f/img.height)
                    extra.canvas.drawBitmap(img,null,RectF(36f,86f,36f+img.width*k,86f+img.height*k),null)
                    img.recycle();doc.finishPage(extra)
                }
                try{pdf.outputStream().use{doc.writeTo(it)}}finally{doc.close()}
                val uri=FileProvider.getUriForFile(app,app.packageName+".laudos",pdf)
                app.runOnUiThread{
                    val intent=Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uri)
                    intent.clipData=ClipData.newRawUri("PDF",uri)
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching{app.startActivity(Intent.createChooser(intent,"Compartilhar relatório"))}
                      .onFailure{send("window.erroPDF()")}
                }
            }catch(_:Exception){send("window.erroPDF()")}
        }
    }
}