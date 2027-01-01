package app.afterrain.wallet

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

// Rules for typed amounts and the trend axis. No Android dependencies.

/** Whether the field may hold this text while it is being typed. */
fun fits(value:String,decimals:Int=2,whole:Int=10)=
    Regex("[0-9]{0,$whole}([.][0-9]{0,$decimals})?").matches(value)

/** "12." and ".5" are still being typed; this is the number they stand for. */
fun settled(value:String):String{
    val v=value.removeSuffix(".")
    return if(v.startsWith("."))"0$v" else v
}

fun positive(value:String)=runCatching{cents(settled(value))>0}.getOrDefault(false)

/** Axis labels for amounts in cents, with just enough decimals to tell them apart. */
fun axisLabels(ticks:List<Long>):List<String>{
    val span=(ticks.maxOrNull()?:0L)-(ticks.minOrNull()?:0L)
    val digits=if(span>=10000L)0 else 2
    return ticks.map{n->
        val v=BigDecimal.valueOf(n).movePointLeft(2).setScale(digits,RoundingMode.HALF_UP)
        (if(v.signum()<0)"−" else "")+String.format(Locale.US,"%,.${digits}f",v.abs())
    }
}
