package com.example

import android.graphics.*
import androidx.core.graphics.PathParser
import kotlin.math.*

/** Artwork in 320 x 400 coordinates. Rasterize once, composite two moving layers. */
internal class HeartArt {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private fun layer(block: Canvas.() -> Unit): Bitmap {
        val b = Bitmap.createBitmap(960,1200,Bitmap.Config.ARGB_8888)
        Canvas(b).apply { scale(3f,3f); block() }
        return b
    }
    private fun Canvas.shape(data:String, x:Float, y:Float, r:Float, vararg palette:String) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(x,y,r,palette.map { Color.parseColor("#"+it) }.toIntArray(),null,Shader.TileMode.CLAMP)
        drawPath(requireNotNull(PathParser.createPathFromPathData(data)),p)
    }
    private fun Canvas.line(data:String, width:Float, color:Long) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style=Paint.Style.STROKE
        p.strokeCap=Paint.Cap.ROUND
        p.strokeWidth=width
        p.color=color.toInt()
        drawPath(requireNotNull(PathParser.createPathFromPathData(data)),p)
    }
    private val arch = layer {
        shape("M40 168 L35 65 Q48 54 70 62 L75 99 L23 98 L20 128 L55 131 L78 207 Z",47f,79f,99f,"ACC8E6","526994","25213F")
        shape("M80 156 C69 113 80 76 107 61 L94 29 Q104 20 117 24 L126 50 L140 47 L139 14 Q150 10 161 14 L162 48 L178 50 L187 20 Q200 19 209 27 L198 57 C236 81 241 111 235 165 L190 163 C194 98 128 85 132 157 Z",132f,59f,110f,"FFAD87","EF5645","AB2132","4A0B21")
        line("M93 104 Q100 74 136 66 M151 25 L152 43 M196 31 L190 52",4f,0x68FFDEC4)
        shape("M100 170 C120 120 176 119 245 125 L285 114 L292 140 L253 154 L279 154 L284 180 L199 204 Z",248f,146f,101f,"FF876B","B62437","540F27")
        shape("M118 181 C135 135 127 100 195 96 Q231 97 275 75 L286 108 C232 141 192 107 182 194 Z",182f,111f,87f,"BDDCF0","7196B9","424775","282040")
        line("M148 150 Q154 110 195 108 Q229 108 265 91",4f,0x73E0F9FF)
        line("M44 73 L47 133",4f,0x66FFFFFF)
    }
    private val muscle = layer {
        shape("M44 209 C54 146 121 142 173 154 C219 137 262 165 272 213 C287 271 271 345 247 373 C234 389 202 374 181 361 C117 325 30 295 44 209 Z",171f,209f,165f,"FF9270","F35242","CA2437","8B112B","430920")
        shape("M50 207 Q64 167 138 160 C212 183 166 264 237 368 C205 370 156 328 114 307 Q23 263 50 207 Z",102f,213f,145f,"FFAB88","F56857","D23440","80142C","5D0A1E")
        shape("M44 219 Q15 169 49 133 C78 107 103 119 129 155 Q119 171 94 167 Q69 167 44 219 Z",69f,141f,71f,"FF9876","D43A42","8C1733","461127")
        shape("M181 171 C181 135 225 127 251 154 Q281 174 263 205 Q246 181 219 184 Q196 185 181 171 Z",224f,149f,55f,"FF9773","D4373B","6F1027")
        for(i in 0..10) {
            val x = 194+i*6
            line("M$x 205 q20 55 14 92",1.1f,0x22FFBA93)
        }
        fun coronary(d:String,w:Float,blue:Boolean=false) {
            line(d,w+2f,0x66490921)
            line(d,w,if(blue) 0xFF574064 else 0xFFB72A36)
            save(); translate(-.7f,-.7f)
            line(d,w*.36f,if(blue) 0xFFACA4CD else 0xFFFFA37A)
            restore()
        }
        coronary("M136 157 C184 175 158 216 184 246 S197 310 238 362",6f)
        coronary("M158 161 C190 194 164 205 194 245 Q211 264 210 298 T242 354",3f,true)
        coronary("M171 196 Q143 180 110 190 T50 228",4f)
        coronary("M113 190 Q97 209 70 212 L52 245 M98 201 Q100 230 78 246",2f)
        coronary("M174 217 Q150 245 126 241 T92 265 M131 242 Q139 279 117 286",2.6f,true)
        coronary("M188 252 C164 271 172 290 142 294 M165 278 Q153 267 137 270",2.4f)
        coronary("M198 292 Q195 316 175 325 M196 302 L181 299",1.8f)
        coronary("M177 185 Q202 175 230 191 T270 224 M229 191 Q221 218 249 228 L257 248",3.4f)
        coronary("M192 245 Q218 230 220 205 M208 233 L226 235 L240 251 M211 284 Q239 272 242 256 M232 274 Q253 273 257 288",2f,true)
        coronary("M220 339 Q240 324 250 301 M239 324 L255 319",1.8f)
        line("M67 178 Q80 148 111 156 M72 227 Q77 218 85 214 M198 151 Q211 142 225 145",3f,0x70FFDBBD)
        line("M250 207 Q261 222 260 244 M67 256 Q78 277 98 286",5f,0x42FFD3B7)
    }
    fun draw(c:Canvas,w:Float,h:Float,t:Float) {
        fun pulse(center:Float, duration:Float):Float {
            val x=(t-center)/duration
            return exp(-x*x)
        }
        val squeeze=pulse(.22f,.084f)+.38f*pulse(.42f,.065f)
        val lift=pulse(.10f,.055f)
        val s=min(w/320f,h/400f)
        c.save()
        c.translate(w/2,h/2)
        c.scale(s,s)
        c.rotate(-2f+1.5f*squeeze)
        c.translate(-160f,-200f)
        c.save()
        c.scale(1f+.023f*squeeze,1f-.025f*lift,155f,165f)
        c.drawBitmap(arch,null,bounds,paint)
        c.restore()
        c.scale(1f-.083f*squeeze+.018f*lift,1f-.06f*squeeze,150f,158f)
        c.drawBitmap(muscle,null,bounds,paint)
        c.restore()
    }
    private val bounds = RectF(0f,0f,320f,400f)
}
