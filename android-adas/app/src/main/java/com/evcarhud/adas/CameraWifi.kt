package com.evcarhud.adas
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object CameraWifi {
    data class Profile(val ssid:String,val password:String)
    private val pending=HashMap<String,Profile>()
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("camera_wifi_profiles",Context.MODE_PRIVATE)
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("lane_camera_wifi_v1",null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("lane_camera_wifi_v1",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun select(kind:String,ssid:String,password:String) { pending[kind]=Profile(ssid,password) }
    @Synchronized fun get(ctx:Context,kind:String):Profile? {
        pending[kind]?.let { return it }
        return stored(ctx,kind)
    }
    private fun stored(ctx:Context,kind:String):Profile? {
        return try {
            val s=prefs(ctx).getString(kind+"_ssid",null) ?: return null
            val b=Base64.decode(prefs(ctx).getString(kind+"_secret",null) ?: return null,Base64.NO_WRAP)
            val c=Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b.copyOfRange(0,12)))
            Profile(s,String(c.doFinal(b.copyOfRange(12,b.size)),Charsets.UTF_8))
        } catch(_:Exception){null}
    }
    @Synchronized fun verified(ctx:Context,kind:String,profile:Profile):Boolean {
        if(pending[kind]!=null && pending[kind]!=profile) return false
        if(pending[kind]==null && stored(ctx,kind)==profile) return true
        return try {
            val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key())
            val b=c.iv+c.doFinal(profile.password.toByteArray(Charsets.UTF_8))
            val ok=prefs(ctx).edit().putString(kind+"_ssid",profile.ssid).putString(kind+"_secret",Base64.encodeToString(b,Base64.NO_WRAP)).commit()
            val verified=ok && stored(ctx,kind)==profile
            if(verified) pending.remove(kind)
            verified
        } catch(_:Exception){false}
    }
    @Synchronized fun forget(ctx:Context,kind:String){pending.remove(kind);prefs(ctx).edit().remove(kind+"_ssid").remove(kind+"_secret").remove(kind+"_ok").apply()}
    fun hidden(ctx:Context,kind:String)=prefs(ctx).getBoolean(kind+"_hidden",true)
    fun setHidden(ctx:Context,kind:String,b:Boolean){prefs(ctx).edit().putBoolean(kind+"_hidden",b).apply()}
    @Volatile var failure:String?=null
    /** 70mai low latency (04/12): camera da tung len hinh (Wi-Fi an hoac Wi-Fi thuong) -> lan mo app sau tu noi, khong hien hop chon lai. Khong luu mat khau o day. */
    fun markOk(ctx:Context,kind:String){ if(!everOk(ctx,kind)) prefs(ctx).edit().putBoolean(kind+"_ok",true).apply() }
    fun everOk(ctx:Context,kind:String)=prefs(ctx).getBoolean(kind+"_ok",false)
}
