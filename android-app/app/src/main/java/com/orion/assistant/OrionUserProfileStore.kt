package com.orion.assistant

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Profil saisi volontairement, chiffré localement avec Android Keystore. */
class OrionUserProfileStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "orion_user_profile.db", null, 1) {
    data class Entry(val category: String, val label: String, val value: String)
    companion object { private const val KEY_ALIAS = "orion_user_profile_aes_v1" }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE profile (id INTEGER PRIMARY KEY AUTOINCREMENT, category TEXT NOT NULL, label_cipher BLOB NOT NULL, label_nonce BLOB NOT NULL, value_cipher BLOB NOT NULL, value_nonce BLOB NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX profile_updated_idx ON profile(updated_at DESC)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    fun save(category: String, label: String, value: String): Boolean {
        val c=category.trim().take(80); val l=label.trim().take(100); val v=value.trim().take(3000)
        if(c.isBlank() || l.isBlank() || v.isBlank() || unsafe(v)) return false
        return runCatching {
            val (lc,ln)=encrypt(l); val (vc,vn)=encrypt(v)
            val existing=all().firstOrNull { it.category==c && it.label==l }
            val values=ContentValues().apply { put("category",c); put("label_cipher",lc); put("label_nonce",ln); put("value_cipher",vc); put("value_nonce",vn); put("updated_at",System.currentTimeMillis()) }
            if(existing!=null) {
                val ids=idsFor(c,l); ids.forEach { writableDatabase.update("profile",values,"id=?",arrayOf(it.toString())) }
                ids.isNotEmpty()
            } else writableDatabase.insertOrThrow("profile",null,values)>0
        }.getOrDefault(false)
    }
    fun all(): List<Entry> {
        val out=mutableListOf<Entry>()
        readableDatabase.rawQuery("SELECT category,label_cipher,label_nonce,value_cipher,value_nonce FROM profile ORDER BY updated_at DESC",null).use { c ->
            while(c.moveToNext()) runCatching { Entry(c.getString(0),decrypt(c.getBlob(1),c.getBlob(2)),decrypt(c.getBlob(3),c.getBlob(4))) }.getOrNull()?.let(out::add)
        }
        return out
    }
    private fun idsFor(category:String,label:String):List<Long> {
        val ids=mutableListOf<Long>()
        readableDatabase.rawQuery("SELECT id,label_cipher,label_nonce FROM profile WHERE category=?",arrayOf(category)).use { c ->
            while(c.moveToNext()) if(runCatching { decrypt(c.getBlob(1),c.getBlob(2)) }.getOrNull()==label) ids+=c.getLong(0)
        }; return ids
    }
    fun delete(category:String,label:String):Boolean = idsFor(category,label).sumOf { writableDatabase.delete("profile","id=?",arrayOf(it.toString())) }>0
    fun contextForAssistant(maxChars:Int=5000):String = buildString {
        all().forEach { e -> if(length<maxChars) append("• [").append(e.category).append("] ").append(e.label).append(" : ").append(e.value).append('\n') }
    }.take(maxChars)
    private fun unsafe(v:String):Boolean {
        val n=v.lowercase()
        return listOf("mot de passe","password","code pin","code puk","cvv","cryptogramme","clé privée","private key","phrase de récupération","secret api","access token","numéro de carte bancaire").any(n::contains)
    }
    private fun encrypt(v:String):Pair<ByteArray,ByteArray> { val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key()); return c.doFinal(v.toByteArray(Charsets.UTF_8)) to c.iv }
    private fun decrypt(v:ByteArray,n:ByteArray):String { val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,n)); return String(c.doFinal(v),Charsets.UTF_8) }
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; (ks.getKey(KEY_ALIAS,null) as? SecretKey)?.let { return it }
        val gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(KEY_ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).setRandomizedEncryptionRequired(true).build())
        return gen.generateKey()
    }
}
