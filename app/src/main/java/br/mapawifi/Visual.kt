package br.mapawifi
import android.opengl.EGL14 as E
import android.opengl.GLES20
import android.opengl.GLES11Ext
import com.google.ar.core.*
import android.app.Activity

// Sessão exclusiva: o vídeo não é gravado nem enviado ao WebView.
class Visual(private val activity:Activity,private val report:(String)->Unit) : Thread("SIM-Visual"){
    @Volatile var running=true
    override fun run(){
        val display=E.eglGetDisplay(E.EGL_DEFAULT_DISPLAY)
        var context=E.EGL_NO_CONTEXT
        var surface=E.EGL_NO_SURFACE
        var session:Session?=null
        try{
            val version=IntArray(2)
            check(E.eglInitialize(display,version,0,version,1))
            val configs=arrayOfNulls<android.opengl.EGLConfig>(1)
            val spec=intArrayOf(E.EGL_SURFACE_TYPE,E.EGL_PBUFFER_BIT,E.EGL_RENDERABLE_TYPE,E.EGL_OPENGL_ES2_BIT,E.EGL_NONE)
            check(E.eglChooseConfig(display,spec,0,configs,0,1,IntArray(1),0))
            context=E.eglCreateContext(display,configs[0],E.EGL_NO_CONTEXT,intArrayOf(E.EGL_CONTEXT_CLIENT_VERSION,2,E.EGL_NONE),0)
            surface=E.eglCreatePbufferSurface(display,configs[0],intArrayOf(E.EGL_WIDTH,1,E.EGL_HEIGHT,1,E.EGL_NONE),0)
            check(E.eglMakeCurrent(display,surface,surface,context))
            val textures=IntArray(1)
            GLES20.glGenTextures(1,textures,0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,textures[0])
            if(!running)return
            val ar=Session(activity)
            session=ar
            ar.configure(Config(ar).apply{updateMode=Config.UpdateMode.BLOCKING;planeFindingMode=Config.PlaneFindingMode.DISABLED})
            ar.setCameraTextureName(textures[0])
            ar.resume()
            var last=0L
            while(running){
                val frame=ar.update()
                if(frame.timestamp-last<65000000L)continue
                last=frame.timestamp
                val cam=frame.camera
                val p=cam.pose.translation
                if(cam.trackingState==TrackingState.TRACKING&&p.all{it.isFinite()})
                    report("window.poseVisual(${p[0]},${p[2]})")
                else report("window.poseVisual(null,null)")
            }
        }catch(_:Exception){if(running)report("window.falhaVisual()")}
        finally{
            runCatching{session?.pause()}
            runCatching{session?.close()}
            E.eglMakeCurrent(display,E.EGL_NO_SURFACE,E.EGL_NO_SURFACE,E.EGL_NO_CONTEXT)
            if(surface!=E.EGL_NO_SURFACE)E.eglDestroySurface(display,surface)
            if(context!=E.EGL_NO_CONTEXT)E.eglDestroyContext(display,context)
            E.eglTerminate(display)
        }
    }
}