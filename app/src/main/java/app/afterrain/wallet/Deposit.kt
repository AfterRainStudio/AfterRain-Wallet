package app.afterrain.wallet

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.math.RoundingMode
import org.json.JSONObject

data class Deposit(val amount:Long,val start:LocalDate,val due:LocalDate,val rate:String,val note:String,val closed:Boolean){
    init{
        require(amount in 1..LIMIT){"本金必须大于 0"}
        require(start.year in 1900..9999&&due.year in 1900..9999&&due>start){"到期日应晚于存入日"}
        require(note.length<=40){"备注最多 40 字"}
        require(rate.isEmpty()||rate.matches(Regex("[0-9]{1,2}([.][0-9]{1,4})?"))){"年利率请填数字，如 1.50，最多四位小数"}
    }
    fun status(today:LocalDate):String{
        val days=ChronoUnit.DAYS.between(today,due)
        return when{
            closed->"已取出"
            days<0->"已到期"
            days==0L->"今天到期"
            else->"还有 ${days} 天"
        }
    }
    fun estimate():Long?{
        val months=(due.year-start.year)*12+due.monthValue-start.monthValue
        if(rate.isEmpty()||start.plusMonths(months.toLong())!=due)return null
        return amount.toBigDecimal().multiply(rate.toBigDecimal()).multiply(months.toBigDecimal())
            .divide(1200.toBigDecimal(),0,RoundingMode.HALF_UP).longValueExact()
    }
    fun json()=JSONObject().put("amount",amount).put("start",start.toString()).put("due",due.toString())
        .put("note",note).put("rate",rate).put("closed",closed)
}
