package com.example

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

private data class Entry(val id:String, val group:String, val title:String, val glyph:ImageVector, val tint:Color)

private val catalog = listOf(
    Entry("voice","Asistan","Ad, ses ve uyandırma",Icons.Default.Mic,Color(0xFF6366CE)),
    Entry("memory","Asistan","Kalıcı hafıza",Icons.Default.List,Color(0xFF248D9C)),
    Entry("profile","Asistan","Karakter ve profil",Icons.Default.Face,Color(0xFFB15695)),
    Entry("session","Canlı kontrol","Oturum ve görevler",Icons.Default.PlayArrow,Color(0xFF168C83)),
    Entry("camera","Canlı kontrol","Kamera ve takip",Icons.Default.CameraAlt,Color(0xFF337FAF)),
    Entry("privacy","Canlı kontrol","Güvenlik ve izinler",Icons.Default.Lock,Color(0xFF347BDD)),
    Entry("key","Sistem","API anahtarı",Icons.Default.Key,Color(0xFFBF7428)),
    Entry("updates","Sistem","Güncellemeler",Icons.Default.Update,Color(0xFF447D9D)),
    Entry("logs","Sistem","Tanılama",Icons.Default.Timeline,Color(0xFF626F85))
)

@Composable
internal fun SettingsCatalog(page:String, name:String, active:Boolean, hasKey:Boolean, access:Boolean,
    update:Boolean, open:(String)->Unit, back:()->Unit, body:@Composable ColumnScope.()->Unit) {
    val paper=Color(0xFFF4F6FA)
    val secondary=Color(0xFF53647B)
    val scroll=rememberScrollState()
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(paper).safeDrawingPadding().imePadding()) {
        TextButton(onClick=back, modifier=Modifier.padding(start=12.dp)) {
            Icon(Icons.Default.ChevronLeft,null)
            Text(if(page=="menu") "Ana ekran" else "Ayarlar")
        }
        key(page) {
            Column(Modifier.fillMaxWidth().verticalScroll(if(page=="menu") scroll else rememberScrollState())
                .padding(horizontal=20.dp).padding(bottom=32.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(catalog.find { it.id==page }?.title ?: "Ayarlar", fontWeight=FontWeight.Bold,fontSize=30.sp)
                if(page=="menu") {
                    OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                        shape=RoundedCornerShape(20.dp), placeholder={ Text("Ayarlarda ara") },
                        leadingIcon={ Icon(Icons.Default.Search,null) })
                    val info=mapOf("voice" to name, "memory" to "Hitap ve öğrenilen tercihler", "profile" to "Kişilik, yüz ve cihaz belleği",
                        "session" to if(active) "Canlı · Kontroller ve yazılı komut" else "Ses ve ekran paylaşımı",
                        "camera" to "Ön ve arka kamera · Kuş takibi",
                        "privacy" to if(access) "Ben miyim? · Erişilebilirlik açık" else "Ben miyim? · Erişilebilirlik kapalı",
                        "key" to if(hasKey) "Kayıtlı" else "Kurulum gerekli",
                        "updates" to if(update) "Yeni sürüm mevcut" else "Sürümü kontrol et",
                        "logs" to "Bağlantı ve işlem kayıtları")
                    val groups=catalog.filter {
                        (it.group+" "+it.title+" "+info[it.id]).contains(query.trim(),ignoreCase=true)
                    }.groupBy { it.group }
                    if(groups.isEmpty()) Text("Eşleşen ayar bulunamadı.", color=secondary)
                    groups.forEach { (title,items) ->
                        Text(title,Modifier.padding(start=6.dp,top=6.dp),fontSize=14.sp,color=secondary)
                        Surface(shape=RoundedCornerShape(24.dp),color=Color.White) {
                            Column {
                                items.forEachIndexed { index,e ->
                                    if(index>0) HorizontalDivider(Modifier.padding(start=68.dp),color=paper)
                                    Row(Modifier.fillMaxWidth().clickable { open(e.id) }.padding(15.dp),
                                        verticalAlignment=Alignment.CenterVertically) {
                                        Box(Modifier.size(40.dp).background(e.tint.copy(alpha=.12f),RoundedCornerShape(14.dp)),
                                            contentAlignment=Alignment.Center) { Icon(e.glyph,null,tint=e.tint) }
                                        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                                            Text(e.title,fontWeight=FontWeight.SemiBold)
                                            Text(info[e.id].orEmpty(),fontSize=12.sp,color=secondary)
                                        }
                                        Icon(Icons.Default.ChevronRight,null,tint=secondary)
                                    }
                                }
                            }
                        }
                    }
                } else Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),color=Color.White) {
                    Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=body)
                }
            }
        }
    }
}
