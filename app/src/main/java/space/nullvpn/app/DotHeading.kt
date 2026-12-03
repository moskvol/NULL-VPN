package space.nullvpn.app

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.heading as semanticHeading
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import kotlin.math.*

// Original raster-to-dot renderer, including Cyrillic; optional locally licensed Ndot font.
@Composable fun DotHeading(value:String,requested:Int){
    val context=LocalContext.current;val color=MaterialTheme.colorScheme.onSurface
    val licensed=remember{runCatching{Typeface.createFromAsset(context.assets,"ndot.ttf")}.getOrNull()}
    // Use real Ndot for ASCII if provided; preserve visible Cyrillic via the dot renderer.
    if(licensed!=null && value.all{it.code in 32..126}){Text(value,fontFamily=FontFamily(licensed),fontSize=requested.sp);return}
    val glyphs=remember(value){val p=Paint().apply{typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD);textSize=13f;isAntiAlias=false;this.color=android.graphics.Color.WHITE};val w=ceil(p.measureText(value)).toInt().coerceAtLeast(1)+2;val b=Bitmap.createBitmap(w,16,Bitmap.Config.ARGB_8888);android.graphics.Canvas(b).drawText(value,1f,12f,p);val points=buildList{for(y in 0 until 16)for(x in 0 until w)if(android.graphics.Color.alpha(b.getPixel(x,y))>100)add(x to y)};b.recycle();w to points}
    BoxWithConstraints {val scale=min(requested/16f,maxWidth.value.coerceAtLeast(1f)/glyphs.first);Canvas(Modifier.width((glyphs.first*scale).dp).height((16*scale).dp).semantics{contentDescription=value;semanticHeading()}){val cell=size.height/16;glyphs.second.forEach{(x,y)->drawCircle(color,cell*.38f,Offset((x+.5f)*cell,(y+.5f)*cell))}}}
}
