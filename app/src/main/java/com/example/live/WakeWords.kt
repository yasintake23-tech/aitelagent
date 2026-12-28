package com.example.live

import java.util.Locale
import java.text.Normalizer

internal object WakeWords {
    private val aliases=listOf("hey buraya bak","hey beni dinle","hey asistan")
    private fun normalized(s:String)=Normalizer.normalize(s.lowercase(Locale.ROOT),Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"),"").replace('ı','i')
    fun aliasCommand(text:String):String? {
        val words=Regex("[\\p{L}\\p{N}]+").findAll(text).toList()
        for(alias in aliases) {
            val count=alias.split(" ").size
            if(words.size>=count && normalized(words.take(count).joinToString(" "){it.value})==alias)
                return text.substring(words[count-1].range.last+1).trimStart { it.isWhitespace() || it in ",.:!?-" }
        }
        return null
    }
    fun matches(text:String,name:String):Boolean {
        if(aliasCommand(text)!=null) return true
        // Only an address at the start of speech, not mentions in conversation.
        return LivePreferences.addressedCommand(text,name)!=null
    }
}
