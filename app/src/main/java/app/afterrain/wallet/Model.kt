package app.afterrain.wallet
import org.json.*
import java.time.LocalDate
import java.util.Locale
import kotlin.math.*

const val LIMIT = 999999999999L
fun money(n:Long)=(if(n<0)"−" else "")+"¥"+String.format(Locale.US,"%,d.%02d",abs(n)/100,abs(n)%100)
fun cents(s:String):Long {
    require(Regex("[+-]?[0-9]{1,10}(\\.[0-9]{1,2})?").matches(s.trim())){"金额最多两位小数"}
    return s.trim().toBigDecimal().movePointRight(2).longValueExact()
}
data class Tx(val date:String,val note:String,val n:Long,val apply:Boolean){
    init { require(note.length<=160 && n in -LIMIT..LIMIT && LocalDate.parse(date).toString()==date) }
    val delta get()=if(apply)n else 0L
    fun json()=JSONObject().put("date",date).put("note",note).put("n",n).put("apply",apply)
}
data class Card @JvmOverloads constructor(val name:String,val kind:String,val bal:Long,val src:String,val printed:Boolean,val log:List<Tx>,val deposits:List<Deposit> = emptyList()){
    init {require(bal in -LIMIT..LIMIT && name.length<=80 && src.startsWith("data:image/jpeg;base64,")){"卡片或金额格式错误"}}
    val principal get()=deposits.filterNot{it.closed}.sumOf{it.amount}
    fun change(i:Int,t:Tx?):Card {
        val l=log.toMutableList()
        val diff=(t?.delta?:0L)-(l.getOrNull(i)?.delta?:0L)
        if(i>=0)l.removeAt(i)
        if(t!=null)l.add(if(i<0)0 else i,t)
        return copy(log=l,bal=bal+diff)
    }
    fun json()=JSONObject().put("name",name).put("kind",kind).put("bal",bal).put("src",src).put("printed",printed).put("deposits",JSONArray().also{a->deposits.forEach{a.put(it.json())}}).put("log",JSONArray().also{a->log.forEach{a.put(it.json())}})
}
fun pack(cards:List<Card>,local:Boolean=false)=JSONObject().put("version",1).put("cards",JSONArray().also{a->cards.forEach{c->a.put(c.json())}}).toString()
fun unpack(raw:String,local:Boolean=false):List<Card>{
    val obj=JSONObject(raw)
    require(obj.getInt("version")==1)
    val a=obj.getJSONArray("cards")
    return List(a.length()){i->
        val c=a.getJSONObject(i)
        val terms=if(c.has("deposits"))c.getJSONArray("deposits") else JSONArray()
        val l=c.getJSONArray("log")
        Card(c.getString("name"),c.getString("kind"),c.getLong("bal"),c.getString("src"),c.optBoolean("printed",false),List(l.length()){j->
            val t=l.getJSONObject(j)
            Tx(t.getString("date"),t.getString("note"),t.getLong("n"),t.getBoolean("apply"))
        },List(terms.length()){j->
            val o=terms.getJSONObject(j)
            Deposit(o.getLong("amount"),LocalDate.parse(o.getString("start")),LocalDate.parse(o.getString("due")),o.getString("rate"),o.getString("note"),o.getBoolean("closed"))
        })
    }
}
fun csv(log:List<Tx>)="\uFEFF日期,金额,备注\n"+log.joinToString("\n"){ t->
    val s=t.note.replace(Regex("^[=+@-]"),"'$0").replace("\"","\"\"")
    t.date+","+t.n.toBigDecimal().movePointLeft(2).toPlainString()+",\""+s+"\""
}
fun parseCsv(s:String):List<Tx>{
    val lines=s.removePrefix("\uFEFF").trim().lines()
    require(lines.size>1 && lines[0].trim()=="日期,金额,备注"){"首行应为 日期,金额,备注"}
    return lines.drop(1).map{line->
        val a=line.split(',',limit=3)
        val n=cents(a[1]);require(n!=0L)
        Tx(a[0].trim(),a[2].trim().removeSurrounding("\"").replace("\"\"","\""),n,false)
    }
}
// Normalized, critically damped step. The stack opens as it travels.
fun arrival(seconds:Float):Float{
    val x=seconds.coerceAtLeast(0f)*18.5f
    return 1f-(1+x)*exp(-x)
}
fun spring(t:Float,initial:Float,end:Float,velocity:Float):Float{
    val d=initial-end
    return end+(d+(velocity+19f*d)*t)*exp(-19f*t)
}

// Reorder only the visible subset. Hidden cards retain their original slots.
fun moveCard(cards:List<Card>,slots:List<Int>,from:Int,to:Int):List<Card>{
    val visible=slots.map{cards[it]}.toMutableList()
    visible.add(to,visible.removeAt(from))
    return cards.toMutableList().apply{slots.forEachIndexed{i,slot->this[slot]=visible[i]}}
}
