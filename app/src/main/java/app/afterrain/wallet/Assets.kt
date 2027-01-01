package app.afterrain.wallet
import java.time.LocalDate
import java.util.Locale

class Totals(cards:List<Card>,today:LocalDate){
    val cash=cards.sumOf{it.bal}
    val fixed=cards.sumOf{it.principal}
    val total=cash+fixed
    val days=LongArray(7)
    // Whether any entry of these seven days moved a balance.
    var synced=false
        private set
    init{
        val dates=(0..6).associateBy{today.minusDays((6-it).toLong()).toString()}
        for(card in cards)for(t in card.log)dates[t.date]?.let{
            days[it]+=t.delta
            if(t.apply)synced=true
        }
    }
    val change get()=days.last()
    val trend=LongArray(8).also{a->a[7]=total;for(i in 6 downTo 0)a[i]=a[i+1]-days[i]}
    fun deltaText():String{
        val base=total-change
        val pct=if(base>0)String.format(Locale.US," (%+.2f%%)",100.0*change/base) else ""
        return (if(change>0)"+" else "")+money(change)+pct
    }
}
